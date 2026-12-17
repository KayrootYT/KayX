package com.kayx.manager.data.filesystem

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.kayx.manager.R
import com.kayx.manager.data.storage.OfflineStorageInventorySnapshotStore
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Durable executor for user-initiated local/SAF transfers.
 *
 * The operation ID is the only WorkManager input; the bounded operation store owns the plan.
 * A RUNNING operation encountered on a later worker start is ambiguous and is never replayed.
 */
class StorageTransferWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val app = context.applicationContext
    private val operationId = inputData.getString(KEY_OPERATION_ID).orEmpty()
    private val operations = TransferOperationStore(app.filesDir)
    private val commands = TransferCommandStore(app.filesDir)
    private val recovery = OfflineTransferRecoveryStore(app.filesDir)

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        if (!operationId.matches(Regex("[A-Za-z0-9_-]{1,64}"))) return@withContext Result.failure()
        val operation = operations.list().firstOrNull { it.id == operationId }
            ?: return@withContext Result.failure()

        // A cancel can be persisted before WorkManager starts this queued worker.
        // Finalize that explicit intent before the generic interrupted-work recovery
        // path, otherwise a transfer that never began is incorrectly marked NEEDS_REVIEW.
        if (shouldFinalizeCancelBeforeStart(operation.state, commands.command(operationId))) {
            val cancelled = operation.copy(
                state = TransferOperationStore.OperationState.CANCELLED,
                items = operation.items.map { item ->
                    if (item.state == TransferOperationStore.ItemState.RUNNING)
                        item.copy(state = TransferOperationStore.ItemState.FAILED) else item
                }
            )
            if (!operations.update(cancelled)) return@withContext Result.failure()
            recovery.clear()
            commands.clear(operationId)
            return@withContext Result.success(workDataOf(
                KEY_MESSAGE to "Transfer cancelled before it started",
                KEY_FINAL_STATE to TransferOperationStore.OperationState.CANCELLED.name
            ))
        }
        if (!canStartQueuedTransfer(operation.state)) {
            // WorkManager may redeliver after a process/OS stop. Never replay a possibly
            // partially committed operation; preserve item checkpoints for manual review.
            if (requiresManualReview(operation.state)) {
                operations.update(operation.copy(
                    state = TransferOperationStore.OperationState.NEEDS_REVIEW,
                    items = operation.items.map { item ->
                        if (item.state == TransferOperationStore.ItemState.RUNNING)
                            item.copy(state = TransferOperationStore.ItemState.NEEDS_REVIEW) else item
                    }
                ))
                recovery.markNeedsReview()
            }
            return@withContext Result.success()
        }
        var durable = operation.copy(state = TransferOperationStore.OperationState.RUNNING)
        if (!operations.update(durable)) return@withContext Result.failure()
        val recoveryRecord = OfflineTransferRecoveryStore.Record(
            sources = durable.items.map { it.sourceKey },
            destination = durable.destinationKey,
            moving = durable.moving,
            conflictPolicy = durable.conflictPolicy,
            state = OfflineTransferRecoveryStore.State.RUNNING,
            startedAtMillis = durable.createdAtMillis
        )
        val recoverySaved = recovery.load()?.let {
            // ViewModel created this marker before enqueueing. A matching marker is accepted.
            it.sources == recoveryRecord.sources && it.destination == recoveryRecord.destination &&
                it.moving == recoveryRecord.moving
        } ?: recovery.begin(recoveryRecord)
        if (!recoverySaved) {
            operations.update(durable.copy(state = TransferOperationStore.OperationState.NEEDS_REVIEW))
            return@withContext Result.failure()
        }

        try {
            setForeground(createForegroundInfo(0, durable.items.size, "Preparing"))
            val destination = StorageLocation.fromStableKey(durable.destinationKey)
                ?: StorageLocation.Local(File(durable.destinationKey))
            val localUndoTargets = if (destination is StorageLocation.Local &&
                durable.items.all { (StorageLocation.fromStableKey(it.sourceKey) ?: StorageLocation.Local(File(it.sourceKey))) is StorageLocation.Local } &&
                durable.conflictPolicy != Conflict.REPLACE) {
                val reserved = linkedSetOf<String>()
                durable.items.map { item ->
                    val source = StorageLocation.fromStableKey(item.sourceKey) as? StorageLocation.Local
                        ?: StorageLocation.Local(File(item.sourceKey))
                    val target = if (durable.conflictPolicy == Conflict.KEEP_BOTH)
                        FileOps.uniqueName(destination.directory, source.directory.name, reserved)
                    else File(destination.directory, source.directory.name)
                    reserved += target.absolutePath
                    target
                }
            } else emptyList()
            val safUndoMoves = if (durable.moving && destination is StorageLocation.Saf &&
                durable.conflictPolicy != Conflict.REPLACE &&
                durable.items.all { StorageLocation.fromStableKey(it.sourceKey) is StorageLocation.Saf }) {
                val context = app
                val candidates = durable.items.map { item ->
                    val source = StorageLocation.fromStableKey(item.sourceKey) as StorageLocation.Saf
                    val name = source.relativePath.substringAfterLast('/')
                    source to StorageLocation.Saf(destination.treeUri,
                        listOf(destination.relativePath, name).filter { it.isNotBlank() }.joinToString("/"))
                }
                val parent = SafRepository.findByRelativePath(context, Uri.parse(destination.treeUri), destination.relativePath)
                if (parent?.isDirectory == true &&
                    candidates.map { it.second.relativePath }.distinct().size == candidates.size &&
                    candidates.all { (_, target) -> parent.findFile(target.relativePath.substringAfterLast('/')) == null })
                    candidates else emptyList()
            } else emptyList()

            val control = FileOps.TransferControl(externalCommand = {
                val command = commands.command(operationId)
                val requestedState = when (command) {
                    TransferCommandStore.Command.RUN -> TransferOperationStore.OperationState.RUNNING
                    TransferCommandStore.Command.PAUSE -> TransferOperationStore.OperationState.PAUSED
                    TransferCommandStore.Command.CANCEL -> TransferOperationStore.OperationState.CANCEL_REQUESTED
                }
                if (durable.state != requestedState &&
                    durable.state !in setOf(TransferOperationStore.OperationState.COMPLETED,
                        TransferOperationStore.OperationState.CANCELLED, TransferOperationStore.OperationState.FAILED,
                        TransferOperationStore.OperationState.NEEDS_REVIEW)) {
                    durable = durable.copy(state = requestedState)
                    operations.update(durable)
                }
                command.name
            })
            var lastCompleted = 0
            var lastReportedIndex = -1
            var lastProgressWriteAt = 0L
            val transfer = StorageTransferRepository().transfer(
                app,
                durable.items.map { it.sourceKey },
                durable.destinationKey,
                durable.moving,
                durable.conflictPolicy,
                control,
                onProgress = { completed, total, name, bytes, totalBytes ->
                    val now = System.currentTimeMillis()
                    if (completed != lastReportedIndex || now - lastProgressWriteAt >= 500L) {
                        setProgressAsync(workDataOf(
                            KEY_COMPLETED to completed, KEY_TOTAL to total,
                            KEY_CURRENT_NAME to name, KEY_BYTES to bytes, KEY_TOTAL_BYTES to totalBytes
                        ))
                        setForegroundAsync(createForegroundInfo(completed, total, name))
                        lastReportedIndex = completed
                        lastProgressWriteAt = now
                    }
                    if (completed != lastCompleted) {
                        recovery.updateProgress(completed)
                        lastCompleted = completed
                    }
                },
                onItemStarted = { index ->
                    val items = durable.items.toMutableList()
                    items[index] = items[index].copy(state = TransferOperationStore.ItemState.RUNNING)
                    durable = durable.copy(items = items)
                    operations.update(durable)
                },
                onItemResult = { index, status, bytes ->
                    val itemState = when (status) {
                        StorageTransferRepository.ItemStatus.COMPLETED -> TransferOperationStore.ItemState.COMPLETED
                        StorageTransferRepository.ItemStatus.SKIPPED -> TransferOperationStore.ItemState.SKIPPED
                        StorageTransferRepository.ItemStatus.FAILED -> TransferOperationStore.ItemState.FAILED
                    }
                    val items = durable.items.toMutableList()
                    items[index] = items[index].copy(state = itemState, bytesCopied = bytes)
                    durable = durable.copy(items = items)
                    operations.update(durable)
                }
            )
            val outcome = transfer.getOrNull()
            val failed = outcome?.failed.orEmpty()
            val complete = transfer.isSuccess && outcome != null && failed.isEmpty() &&
                outcome.cleanupWarnings.isEmpty() && outcome.completed + outcome.skipped == durable.items.size

            // Keep the same undo guarantees as the former ViewModel-owned transfer path.
            var undoWarning = false
            if (complete && outcome!!.completed == durable.items.size && outcome.skipped == 0 &&
                durable.conflictPolicy != Conflict.REPLACE && localUndoTargets.isNotEmpty()) {
                val journal = FileOperationJournal(app.filesDir)
                val saved = runCatching {
                    if (durable.moving) {
                        val moves = durable.items.zip(localUndoTargets).map { (item, target) ->
                            val source = StorageLocation.fromStableKey(item.sourceKey) as StorageLocation.Local
                            source.directory to target
                        }
                        journal.recordMoves(moves)
                    } else localUndoTargets.forEach { target -> check(journal.recordCopy(target)) { "Undo fingerprint could not be saved" } }
                }.isSuccess
                undoWarning = !saved
            }
            if (complete && outcome!!.completed == durable.items.size && outcome.skipped == 0 &&
                durable.moving && safUndoMoves.isNotEmpty()) {
                val targetsMatch = safUndoMoves.all { (source, target) ->
                    SafRepository.findByRelativePath(app, Uri.parse(source.treeUri), source.relativePath) == null &&
                        SafRepository.findByRelativePath(app, Uri.parse(target.treeUri), target.relativePath) != null
                }
                if (targetsMatch) {
                    val saved = runCatching { FileOperationJournal(app.filesDir).recordSafMoves(safUndoMoves) }.isSuccess
                    undoWarning = undoWarning || !saved
                }
            }
            if (outcome != null && outcome.completed > 0) {
                OfflineStorageInventorySnapshotStore(app.filesDir).syncAfterMutation(
                    app, durable.items.map { it.sourceKey }.filterNot { it in failed },
                    durable.destinationKey, durable.moving,
                    recursiveDestination = durable.items.any { key ->
                        val location = StorageLocation.fromStableKey(key.sourceKey)
                            ?: StorageLocation.Local(File(key.sourceKey))
                        when (location) {
                            is StorageLocation.Local -> location.directory.isDirectory
                            is StorageLocation.Saf -> SafRepository.findByRelativePath(
                                app, Uri.parse(location.treeUri), location.relativePath
                            )?.isDirectory == true
                        }
                    }
                )
            }
            val finalState = when {
                control.state == FileOps.TransferState.CANCELLED -> TransferOperationStore.OperationState.CANCELLED
                complete -> TransferOperationStore.OperationState.COMPLETED
                transfer.isFailure || failed.isNotEmpty() -> TransferOperationStore.OperationState.FAILED
                else -> TransferOperationStore.OperationState.NEEDS_REVIEW
            }
            durable = durable.copy(state = if (undoWarning && complete)
                TransferOperationStore.OperationState.NEEDS_REVIEW else finalState)
            operations.update(durable)
            // A user-requested cancellation is a terminal outcome, not a crash.
            // Never leave a recovery marker behind for an operation the user explicitly cancelled.
            if (durable.state == TransferOperationStore.OperationState.CANCELLED ||
                (complete && !undoWarning)) {
                recovery.clear()
            } else {
                recovery.markNeedsReview()
            }
            commands.clear(operationId)
            val message = buildString {
                append(if (durable.moving && outcome?.cleanupWarnings.isNullOrEmpty()) "Moved " else "Copied ")
                append(outcome?.completed ?: 0).append(" item(s)")
                if ((outcome?.skipped ?: 0) > 0) append("; ${outcome!!.skipped} skipped")
                if (failed.isNotEmpty()) append("; ${failed.size} failed")
                if (outcome?.cleanupWarnings?.isNotEmpty() == true) append("; source cleanup incomplete")
                if (undoWarning) append("; undo history could not be saved")
                transfer.exceptionOrNull()?.message?.let { append("; ").append(it) }
            }
            Result.success(workDataOf(KEY_MESSAGE to message, KEY_FINAL_STATE to durable.state.name))
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            val latest = operations.list().firstOrNull { it.id == operationId }
            // WorkManager may stop the worker while a user Cancel command is already
            // persisted. Respect that explicit intent instead of converting it to NEEDS_REVIEW.
            if (commands.command(operationId) == TransferCommandStore.Command.CANCEL) {
                if (latest != null) operations.update(latest.copy(
                    state = TransferOperationStore.OperationState.CANCELLED,
                    items = latest.items.map { if (it.state == TransferOperationStore.ItemState.RUNNING)
                        it.copy(state = TransferOperationStore.ItemState.FAILED) else it }
                ))
                recovery.clear()
                commands.clear(operationId)
            } else {
                if (latest != null) operations.update(latest.copy(
                    state = TransferOperationStore.OperationState.NEEDS_REVIEW,
                    items = latest.items.map { if (it.state == TransferOperationStore.ItemState.RUNNING)
                        it.copy(state = TransferOperationStore.ItemState.NEEDS_REVIEW) else it }
                ))
                recovery.markNeedsReview()
            }
            throw cancelled
        } catch (failure: Throwable) {
            val latest = operations.list().firstOrNull { it.id == operationId }
            if (latest != null) operations.update(latest.copy(state = TransferOperationStore.OperationState.NEEDS_REVIEW))
            recovery.markNeedsReview()
            Result.failure(workDataOf(KEY_MESSAGE to (failure.message ?: "Transfer needs review")))
        }
    }

    private fun createForegroundInfo(completed: Int, total: Int, current: String): ForegroundInfo {
        ensureNotificationChannel()
        val notification = NotificationCompat.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("KayX file transfer")
            .setContentText("$current · $completed/$total")
            .setProgress(total.coerceAtLeast(1), completed.coerceIn(0, total.coerceAtLeast(1)), false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "Pause", actionIntent(TransferCommandStore.Command.PAUSE))
            .addAction(0, "Resume", actionIntent(TransferCommandStore.Command.RUN))
            .addAction(0, "Cancel", actionIntent(TransferCommandStore.Command.CANCEL))
            .build()
        return if (Build.VERSION.SDK_INT >= 29)
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(NOTIFICATION_ID, notification)
    }

    private fun actionIntent(command: TransferCommandStore.Command): PendingIntent {
        val intent = Intent(app, StorageTransferActionReceiver::class.java).apply {
            action = ACTION_COMMAND
            putExtra(KEY_OPERATION_ID, operationId)
            putExtra(KEY_COMMAND, command.name)
        }
        return PendingIntent.getBroadcast(app, command.ordinal + 100, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = app.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "File transfers", NotificationManager.IMPORTANCE_LOW))
        }
    }

    companion object {
        internal fun canStartQueuedTransfer(state: TransferOperationStore.OperationState): Boolean =
            state == TransferOperationStore.OperationState.QUEUED

        internal fun shouldFinalizeCancelBeforeStart(
            state: TransferOperationStore.OperationState,
            command: TransferCommandStore.Command
        ): Boolean = command == TransferCommandStore.Command.CANCEL &&
            state in setOf(TransferOperationStore.OperationState.QUEUED,
                TransferOperationStore.OperationState.CANCEL_REQUESTED)

        internal fun requiresManualReview(state: TransferOperationStore.OperationState): Boolean =
            state == TransferOperationStore.OperationState.RUNNING ||
                state == TransferOperationStore.OperationState.PAUSED ||
                state == TransferOperationStore.OperationState.CANCEL_REQUESTED

        const val KEY_OPERATION_ID = "kayx.transfer.operation_id"
        const val KEY_COMPLETED = "kayx.transfer.completed"
        const val KEY_TOTAL = "kayx.transfer.total"
        const val KEY_CURRENT_NAME = "kayx.transfer.current_name"
        const val KEY_BYTES = "kayx.transfer.bytes"
        const val KEY_TOTAL_BYTES = "kayx.transfer.total_bytes"
        const val KEY_MESSAGE = "kayx.transfer.message"
        const val KEY_FINAL_STATE = "kayx.transfer.final_state"
        const val UNIQUE_PREFIX = "kayx-storage-transfer-"
        const val CHANNEL_ID = "kayx_file_transfers"
        const val NOTIFICATION_ID = 7206
        const val ACTION_COMMAND = "com.kayx.manager.TRANSFER_COMMAND"
        const val KEY_COMMAND = "kayx.transfer.command"

        fun enqueue(context: Context, operationId: String) {
            val request = OneTimeWorkRequestBuilder<StorageTransferWorker>()
                .setInputData(workDataOf(KEY_OPERATION_ID to operationId))
                .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_PREFIX + operationId, ExistingWorkPolicy.KEEP, request
            )
        }
    }
}

/** Notification controls only persist intent; the worker applies it at safe transfer checkpoints. */
class StorageTransferActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != StorageTransferWorker.ACTION_COMMAND) return
        val id = intent.getStringExtra(StorageTransferWorker.KEY_OPERATION_ID) ?: return
        val command = runCatching {
            TransferCommandStore.Command.valueOf(intent.getStringExtra(StorageTransferWorker.KEY_COMMAND).orEmpty())
        }.getOrNull() ?: return
        TransferCommandStore(context.applicationContext.filesDir).set(id, command)
    }
}
