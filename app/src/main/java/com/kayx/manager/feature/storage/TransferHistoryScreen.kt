package com.kayx.manager.feature.storage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.kayx.manager.data.filesystem.StorageTransferWorker
import com.kayx.manager.data.filesystem.TransferCommandStore
import com.kayx.manager.data.filesystem.TransferOperationStore
import com.kayx.manager.data.storage.formatBytes
import com.kayx.manager.feature.tools.ToolScaffold
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.ios.KayXMetricTile
import com.kayx.manager.ui.ios.KayXPageHeader
import com.kayx.manager.ui.theme.Accent
import com.kayx.manager.ui.theme.TextMuted
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class TransferWorkProgress(val completed: Int, val total: Int, val currentName: String, val bytes: Long, val totalBytes: Long)

private fun markTransferNeedsReview(store: TransferOperationStore, operationId: String) {
    val operation = store.list().firstOrNull { it.id == operationId } ?: return
    if (operation.state == TransferOperationStore.OperationState.QUEUED) {
        // A queued request that WorkManager has already stopped never entered the worker's
        // RUNNING phase, so it is safe to surface as a normal failed enqueue.
        store.update(operation.copy(state = TransferOperationStore.OperationState.FAILED))
        return
    }
    if (operation.state !in setOf(
            TransferOperationStore.OperationState.RUNNING,
            TransferOperationStore.OperationState.PAUSED,
            TransferOperationStore.OperationState.CANCEL_REQUESTED
        )) return
    store.update(operation.copy(
        state = TransferOperationStore.OperationState.NEEDS_REVIEW,
        items = operation.items.map { item ->
            if (item.state == TransferOperationStore.ItemState.RUNNING)
                item.copy(state = TransferOperationStore.ItemState.NEEDS_REVIEW) else item
        }
    ))
}

@Composable
fun TransferHistoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    val operations = remember(context) { TransferOperationStore(context.filesDir) }
    val commands = remember(context) { TransferCommandStore(context.filesDir) }
    var records by remember { mutableStateOf(emptyList<TransferOperationStore.Operation>()) }
    var workProgress by remember { mutableStateOf<Map<String, TransferWorkProgress>>(emptyMap()) }
    var busy by remember { mutableStateOf(false) }

    suspend fun refresh() {
        val snapshot = withContext(Dispatchers.IO) {
            val listed = operations.list().sortedByDescending { it.createdAtMillis }
            val activeStates = setOf(
                TransferOperationStore.OperationState.QUEUED,
                TransferOperationStore.OperationState.RUNNING,
                TransferOperationStore.OperationState.PAUSED,
                TransferOperationStore.OperationState.CANCEL_REQUESTED
            )
            val stoppedOperationIds = mutableSetOf<String>()
            val progress = listed.filter { it.state in activeStates }.mapNotNull { operation ->
                runCatching {
                    val info = WorkManager.getInstance(context).getWorkInfosForUniqueWork(
                        StorageTransferWorker.UNIQUE_PREFIX + operation.id
                    ).get().firstOrNull() ?: return@runCatching null
                    if (info.state in setOf(WorkInfo.State.SUCCEEDED, WorkInfo.State.FAILED, WorkInfo.State.CANCELLED)) {
                        stoppedOperationIds += operation.id
                    }
                    operation.id to TransferWorkProgress(
                        completed = info.progress.getInt(StorageTransferWorker.KEY_COMPLETED, 0),
                        total = info.progress.getInt(StorageTransferWorker.KEY_TOTAL, operation.items.size),
                        currentName = info.progress.getString(StorageTransferWorker.KEY_CURRENT_NAME).orEmpty(),
                        bytes = info.progress.getLong(StorageTransferWorker.KEY_BYTES, 0L),
                        totalBytes = info.progress.getLong(StorageTransferWorker.KEY_TOTAL_BYTES, 0L)
                    )
                }.getOrNull()
            }.toMap()
            stoppedOperationIds.forEach { markTransferNeedsReview(operations, it) }
            operations.list().sortedByDescending { it.createdAtMillis } to progress
        }
        records = snapshot.first
        workProgress = snapshot.second
    }
    LaunchedEffect(operations) {
        while (true) {
            refresh()
            delay(1_000)
        }
    }
    fun nameOf(key: String): String {
        val saf = com.kayx.manager.data.filesystem.StorageLocation.fromStableKey(key)
            as? com.kayx.manager.data.filesystem.StorageLocation.Saf
        return saf?.relativePath?.substringAfterLast('/')?.ifBlank { "Storage folder" }
            ?: File(key).name.ifBlank { key }
    }
    fun stateLabel(state: TransferOperationStore.OperationState) = when (state) {
        TransferOperationStore.OperationState.QUEUED -> "Queued"
        TransferOperationStore.OperationState.RUNNING -> "Running"
        TransferOperationStore.OperationState.PAUSED -> "Paused"
        TransferOperationStore.OperationState.CANCEL_REQUESTED -> "Cancelling"
        TransferOperationStore.OperationState.CANCELLED -> "Cancelled"
        TransferOperationStore.OperationState.FAILED -> "Failed"
        TransferOperationStore.OperationState.NEEDS_REVIEW -> "Needs review"
        TransferOperationStore.OperationState.COMPLETED -> "Completed"
    }
    val terminal = setOf(
        TransferOperationStore.OperationState.COMPLETED,
        TransferOperationStore.OperationState.CANCELLED,
        TransferOperationStore.OperationState.FAILED
    )

    ToolScaffold("Transfer history", onBack, snack = snack) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    KayXPageHeader(
                        title = "Transfer activity",
                        eyebrow = "LIVE OPERATIONS",
                        subtitle = "Track file movement, copy jobs and recovery status",
                        actions = {
                            OutlinedButton(onClick = { scope.launch { refresh() } }, enabled = !busy) {
                                Text("Refresh")
                            }
                        }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KayXMetricTile(
                            label = "Active",
                            value = records.count { it.state in setOf(
                                TransferOperationStore.OperationState.RUNNING,
                                TransferOperationStore.OperationState.QUEUED,
                                TransferOperationStore.OperationState.PAUSED,
                                TransferOperationStore.OperationState.CANCEL_REQUESTED
                            ) }.toString(),
                            icon = Icons.Default.Sync,
                            tint = Accent,
                            modifier = Modifier.weight(1f)
                        )
                        KayXMetricTile(
                            label = "Completed",
                            value = records.count { it.state == TransferOperationStore.OperationState.COMPLETED }.toString(),
                            icon = Icons.Default.CheckCircle,
                            tint = androidx.compose.ui.graphics.Color(0xFF32B67A),
                            modifier = Modifier.weight(1f)
                        )
                        KayXMetricTile(
                            label = "Review",
                            value = records.count { it.state == TransferOperationStore.OperationState.NEEDS_REVIEW }.toString(),
                            icon = Icons.Default.WarningAmber,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Text(
                        "Live status refreshes automatically. Interrupted transfers are never replayed automatically.",
                        style = MaterialTheme.typography.bodySmall, color = TextMuted
                    )
                }
            }
            if (records.isEmpty()) {
                item {
                    GlassCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        Text("No transfer history yet", Modifier.padding(18.dp), color = TextMuted)
                    }
                }
            }
            items(records, key = { it.id }) { operation ->
                val completed = operation.items.count { it.state == TransferOperationStore.ItemState.COMPLETED }
                val failed = operation.items.count { it.state == TransferOperationStore.ItemState.FAILED ||
                    it.state == TransferOperationStore.ItemState.NEEDS_REVIEW }
                val copiedBytes = operation.items.sumOf { it.bytesCopied }
                GlassCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(if (operation.moving) "Move" else "Copy", style = MaterialTheme.typography.titleMedium)
                            Text(stateLabel(operation.state), color = if (operation.state == TransferOperationStore.OperationState.FAILED ||
                                operation.state == TransferOperationStore.OperationState.NEEDS_REVIEW) MaterialTheme.colorScheme.error else Accent)
                        }
                        Text("Destination: ${nameOf(operation.destinationKey)}", style = MaterialTheme.typography.bodyMedium)
                        val live = workProgress[operation.id]
                        val progressTotal = live?.total?.takeIf { it > 0 } ?: operation.items.size
                        val progressDone = live?.completed?.coerceIn(0, progressTotal) ?: completed
                        val byteTotal = live?.totalBytes ?: 0L
                        val byteDone = live?.bytes ?: copiedBytes
                        Text("${progressDone}/${progressTotal} items · ${failed} failed / review",
                            style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        if (operation.state in setOf(TransferOperationStore.OperationState.RUNNING, TransferOperationStore.OperationState.QUEUED,
                                TransferOperationStore.OperationState.PAUSED, TransferOperationStore.OperationState.CANCEL_REQUESTED)) {
                            LinearProgressIndicator(
                                progress = { if (byteTotal > 0L) (byteDone.toFloat() / byteTotal.toFloat()).coerceIn(0f, 1f)
                                    else progressDone.toFloat() / progressTotal.toFloat() },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (live?.currentName?.isNotBlank() == true) Text("Current: ${live.currentName}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        if (byteTotal > 0L) Text("${formatBytes(byteDone.coerceAtMost(byteTotal))} / ${formatBytes(byteTotal)}",
                            style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        else if (copiedBytes > 0L) Text("${formatBytes(copiedBytes)} recorded as copied", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        Text("Started: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(operation.createdAtMillis))}",
                            style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        if (operation.state == TransferOperationStore.OperationState.NEEDS_REVIEW) {
                            Text("Check both source and destination before starting another copy or move. KayX will not automatically retry uncertain work.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            operation.items.filter { it.state == TransferOperationStore.ItemState.NEEDS_REVIEW ||
                                it.state == TransferOperationStore.ItemState.FAILED }.take(5).forEach { item ->
                                Text("• ${nameOf(item.sourceKey)} — ${item.state.name.lowercase().replace('_', ' ')}",
                                    style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (operation.state == TransferOperationStore.OperationState.RUNNING) {
                                OutlinedButton(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        val ok = withContext(Dispatchers.IO) { commands.set(operation.id, TransferCommandStore.Command.PAUSE) }
                                        snack.showSnackbar(if (ok) "Pause requested" else "Could not save pause request")
                                        busy = false
                                        refresh()
                                    }
                                }) { Text("Pause") }
                            }
                            if (operation.state == TransferOperationStore.OperationState.PAUSED) {
                                Button(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        val active = withContext(Dispatchers.IO) {
                                            runCatching {
                                                WorkManager.getInstance(context).getWorkInfosForUniqueWork(
                                                    StorageTransferWorker.UNIQUE_PREFIX + operation.id
                                                ).get().any { it.state == WorkInfo.State.RUNNING }
                                            }.getOrDefault(false)
                                        }
                                        if (active) {
                                            val ok = withContext(Dispatchers.IO) { commands.set(operation.id, TransferCommandStore.Command.RUN) }
                                            snack.showSnackbar(if (ok) "Resume requested" else "Could not save resume request")
                                        } else {
                                            withContext(Dispatchers.IO) { markTransferNeedsReview(operations, operation.id) }
                                            snack.showSnackbar("Worker is no longer active. Transfer marked for manual review; inspect files before retrying.")
                                        }
                                        busy = false
                                        refresh()
                                    }
                                }) { Text("Resume") }
                            }
                            if (operation.state == TransferOperationStore.OperationState.RUNNING ||
                                operation.state == TransferOperationStore.OperationState.PAUSED) {
                                OutlinedButton(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        val active = withContext(Dispatchers.IO) {
                                            runCatching {
                                                WorkManager.getInstance(context).getWorkInfosForUniqueWork(
                                                    StorageTransferWorker.UNIQUE_PREFIX + operation.id
                                                ).get().any { it.state == WorkInfo.State.RUNNING }
                                            }.getOrDefault(false)
                                        }
                                        if (active) {
                                            val ok = withContext(Dispatchers.IO) { commands.set(operation.id, TransferCommandStore.Command.CANCEL) }
                                            snack.showSnackbar(if (ok) "Cancel requested" else "Could not save cancel request")
                                        } else {
                                            withContext(Dispatchers.IO) { markTransferNeedsReview(operations, operation.id) }
                                            snack.showSnackbar("Worker is no longer active. Transfer marked for manual review.")
                                        }
                                        busy = false
                                        refresh()
                                    }
                                }) { Text("Cancel") }
                            }
                            if (operation.state in terminal) {
                                OutlinedButton(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        val removed = withContext(Dispatchers.IO) { operations.remove(operation.id) }
                                        snack.showSnackbar(if (removed) "History entry removed" else "Could not remove history entry")
                                        busy = false
                                        refresh()
                                    }
                                }) { Text("Remove") }
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.padding(bottom = 16.dp)) }
        }
    }
}
