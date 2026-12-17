package com.kayx.manager.data.filesystem

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import java.io.File

internal const val MAX_TRANSFER_SIZE_ESTIMATE_ENTRIES = 100_000
internal const val MAX_TRANSFER_SIZE_ESTIMATE_PENDING = 10_000

/** Bounded, interruptible estimate only; actual copy progress is measured from streamed bytes. */
internal fun boundedLocalSizeEstimate(
    root: File,
    maxEntries: Int = MAX_TRANSFER_SIZE_ESTIMATE_ENTRIES,
    maxPending: Int = MAX_TRANSFER_SIZE_ESTIMATE_PENDING,
    checkActive: () -> Unit = {}
): Long {
    require(maxEntries > 0 && maxPending > 0)
    if (java.nio.file.Files.isSymbolicLink(root.toPath()) || !root.exists()) return 0L
    val pending = java.util.ArrayDeque<File>()
    pending.addLast(root)
    var visited = 0
    var total = 0L
    var truncated = false
    while (pending.isNotEmpty() && visited < maxEntries) {
        checkActive()
        val current = pending.removeFirst()
        if (java.nio.file.Files.isSymbolicLink(current.toPath()) || !current.exists()) continue
        visited++
        if (current.isFile) {
            total = (total + current.length().coerceAtLeast(0L)).coerceAtLeast(total)
        } else if (current.isDirectory) {
            val children = current.listFiles() ?: continue
            for (child in children) {
                checkActive()
                if (visited + pending.size >= maxEntries || pending.size >= maxPending) {
                    truncated = true
                    break
                }
                if (!java.nio.file.Files.isSymbolicLink(child.toPath())) pending.addLast(child)
            }
        }
    }
    if (pending.isNotEmpty()) truncated = true
    // A partial size is misleading for percentage/ETA; use item-count progress instead.
    return if (truncated) 0L else total
}

/** Cross-provider transfer dispatcher. SAF keys are resolved via DocumentFile only. */
class StorageTransferRepository {
    data class Outcome(val completed: Int, val failed: List<String>, val cleanupWarnings: List<String> = emptyList(), val skipped: Int = 0)

    private enum class ItemResult { COMPLETED, SKIPPED, FAILED }
    enum class ItemStatus { COMPLETED, SKIPPED, FAILED }

    fun transfer(context: Context?, sourceKeys: List<String>, destinationKey: String, move: Boolean,
        policy: Conflict, control: FileOps.TransferControl,
        onProgress: (Int, Int, String, Long, Long) -> Unit = { _, _, _, _, _ -> },
        onItemStarted: (Int) -> Boolean = { true },
        onItemResult: (Int, ItemStatus, Long) -> Boolean = { _, _, _ -> true }): Result<Outcome> = runCatching {
        val destination = location(destinationKey)
        when (destination) {
            is StorageLocation.Local -> require(destination.directory.isDirectory && destination.directory.canWrite()) {
                "Local destination folder is unavailable or not writable"
            }
            is StorageLocation.Saf -> {
                val ctx = requireNotNull(context) { "SAF operations require Android context" }
                val tree = Uri.parse(destination.treeUri)
                require(SafRepository.hasWriteAccess(ctx, tree)) {
                    "Selected SAF destination is read-only or its write permission was revoked"
                }
                require(SafRepository.findByRelativePath(ctx, tree, destination.relativePath)?.isDirectory == true) {
                    "Selected SAF destination folder is unavailable"
                }
            }
        }
        require(sourceKeys.isNotEmpty()) { "No source items selected" }
        val failures = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var completed = 0
        var skipped = 0
        var checkpointPersistenceFailed = false
        val itemSizes = sourceKeys.map { key -> runCatching { itemSize(context, location(key), control) }.getOrDefault(0L) }
        val totalBytes = itemSizes.sum()
        var completedBytes = 0L
        for ((index, key) in sourceKeys.withIndex()) {
            val source = location(key)
            val itemBytes = itemSizes[index]
            val name = when (source) { is StorageLocation.Local -> source.directory.name; is StorageLocation.Saf -> source.relativePath.substringAfterLast('/') }
            if (control.state == FileOps.TransferState.CANCELLED || control.state == FileOps.TransferState.FAILED) {
                failures.addAll(sourceKeys.drop(index))
                break
            }
            var currentItemBytes = 0L
            val byteCallback: (Long) -> Unit = { delta ->
                currentItemBytes += delta.coerceAtLeast(0L)
                onProgress(index, sourceKeys.size, name, completedBytes + currentItemBytes, totalBytes)
            }
            onProgress(index, sourceKeys.size, name, completedBytes, totalBytes)
            if (!onItemStarted(index)) {
                control.fail()
                failures.addAll(sourceKeys.drop(index))
                checkpointPersistenceFailed = true
                break
            }
            val itemResult = try { transferOne(context, source, destination, move, policy, control, warnings, byteCallback) }
                catch (_: Exception) { ItemResult.FAILED }
            when (itemResult) {
                ItemResult.COMPLETED -> {
                    completed++
                    completedBytes = (completedBytes + maxOf(itemBytes, currentItemBytes)).coerceAtMost(totalBytes)
                }
                ItemResult.SKIPPED -> skipped++
                ItemResult.FAILED -> failures += key
            }
            val durableStatus = when (itemResult) {
                ItemResult.COMPLETED -> ItemStatus.COMPLETED
                ItemResult.SKIPPED -> ItemStatus.SKIPPED
                ItemResult.FAILED -> ItemStatus.FAILED
            }
            // Persist each terminal item result before advancing to the next source.
            // If persistence fails, stop: the durable operation remains RUNNING and will
            // be recovered as NEEDS_REVIEW after process death.
            if (!onItemResult(index, durableStatus, currentItemBytes)) {
                control.fail()
                failures.addAll(sourceKeys.drop(index + 1))
                checkpointPersistenceFailed = true
                break
            }
            onProgress(index + 1, sourceKeys.size, name, completedBytes, totalBytes)
        }
        if (checkpointPersistenceFailed) error("Transfer checkpoint could not be saved; inspect the destination before retrying")
        if (control.state != FileOps.TransferState.CANCELLED) {
            if (failures.isEmpty()) control.complete() else control.fail()
        }
        Outcome(completed, failures, warnings, skipped)
    }

    private fun transferOne(context: Context?, source: StorageLocation, destination: StorageLocation, move: Boolean,
        policy: Conflict, control: FileOps.TransferControl, warnings: MutableList<String>,
        onBytesCopied: (Long) -> Unit): ItemResult {
        val sourceName = when (source) {
            is StorageLocation.Local -> source.directory.name
            is StorageLocation.Saf -> source.relativePath.substringAfterLast('/')
        }
        val destinationExists = when (destination) {
            is StorageLocation.Local -> File(destination.directory, sourceName).exists()
            is StorageLocation.Saf -> SafRepository.findByRelativePath(
                requireNotNull(context) { "SAF operations require Android context" }, Uri.parse(destination.treeUri), destination.relativePath
            )?.findFile(sourceName) != null
        }
        val sameLocalPath = source is StorageLocation.Local && destination is StorageLocation.Local &&
            runCatching { File(destination.directory, sourceName).canonicalFile == source.directory.canonicalFile }.getOrDefault(false)
        if (sameLocalPath && move) return ItemResult.SKIPPED
        if (destinationExists && policy == Conflict.SKIP) return ItemResult.SKIPPED
        // Cross-provider replacement must stage/restore provider documents atomically.
        // Until that is available, fail safely rather than silently turning REPLACE into KEEP_BOTH.
        if (destinationExists && policy == Conflict.REPLACE &&
            !(source is StorageLocation.Local && destination is StorageLocation.Local)) return ItemResult.FAILED
        if (source is StorageLocation.Local && destination is StorageLocation.Local) {
            var itemCompleted = false
            val result = FileOps.transfer(
                listOf(source.directory), destination.directory, move, policy,
                onProgress = { completed, _, _ -> if (completed > 0) itemCompleted = true },
                control = control,
                onBytesCopied = onBytesCopied
            )
            if (result.isSuccess) return ItemResult.COMPLETED
            // FileOps reports source-cleanup failure after retaining the complete destination.
            if (move && itemCompleted) {
                warnings += source.directory.name
                return ItemResult.COMPLETED
            }
            return ItemResult.FAILED
        }
        if (source is StorageLocation.Local && destination is StorageLocation.Saf) {
            val ctx = requireNotNull(context) { "SAF operations require Android context" }
            val tree = Uri.parse(destination.treeUri)
            if (!move) return if (SafRepository.copyLocalFileToTree(ctx, source.directory, tree, destination.relativePath, control, onBytesCopied) != null) ItemResult.COMPLETED else ItemResult.FAILED
            var cleanupFailed = false
            val copied = SafRepository.moveLocalFileToTree(ctx, source.directory, tree, destination.relativePath, control,
                onSourceCleanupFailure = { cleanupFailed = true }, onBytesCopied = onBytesCopied)
            if (cleanupFailed) warnings += source.directory.name
            return if (copied != null) ItemResult.COMPLETED else ItemResult.FAILED
        }
        if (source is StorageLocation.Saf && destination is StorageLocation.Saf) {
            val ctx = requireNotNull(context) { "SAF operations require Android context" }
            val sourceParent = source.relativePath.substringBeforeLast('/', "")
            if (move && source.treeUri == destination.treeUri && sourceParent == destination.relativePath) return ItemResult.SKIPPED
            val doc = resolveDocument(ctx, source) ?: return ItemResult.FAILED
            var cleanupFailed = false
            val copied = if (move) SafRepository.moveDocumentToTree(
                ctx, doc.uri, Uri.parse(destination.treeUri), destination.relativePath, doc.name,
                control, onBytesCopied, onSourceCleanupFailure = { cleanupFailed = true }
            ) else SafRepository.copyDocumentToTree(
                ctx, doc.uri, Uri.parse(destination.treeUri), destination.relativePath, doc.name,
                control, onBytesCopied
            )
            if (cleanupFailed) warnings += (doc.name ?: source.relativePath.substringAfterLast('/'))
            return if (copied != null) ItemResult.COMPLETED else ItemResult.FAILED
        }
        if (source is StorageLocation.Saf && destination is StorageLocation.Local) {
            val ctx = requireNotNull(context) { "SAF operations require Android context" }
            val doc = resolveDocument(ctx, source) ?: return ItemResult.FAILED
            val sourceName = doc.name ?: return ItemResult.FAILED
            if (!isSafeName(sourceName)) return ItemResult.FAILED
            if (doc.isDirectory) {
                val sourcePath = externalStoragePath(ctx, source)
                val destinationPath = runCatching { destination.directory.canonicalFile }.getOrNull()
                if (sourcePath != null && destinationPath != null &&
                    (destinationPath == sourcePath || destinationPath.toPath().startsWith(sourcePath.toPath()))) return ItemResult.FAILED
            }
            val target = uniqueTarget(destination.directory, sourceName, policy) ?: return ItemResult.FAILED
            if (!copySafNode(ctx, doc, target, control, onBytesCopied)) return ItemResult.FAILED
            if (move) {
                try { await(control) } catch (_: Exception) {
                    target.deleteRecursively()
                    return ItemResult.FAILED
                }
                if (!SafRepository.delete(ctx, doc.uri)) warnings += (doc.name ?: target.name)
            }
            return ItemResult.COMPLETED
        }
        return ItemResult.FAILED
    }

    private fun copySafNode(context: Context, source: DocumentFile, target: File, control: FileOps.TransferControl, onBytesCopied: (Long) -> Unit): Boolean {
        return try {
        await(control)
        if (source.isDirectory) {
            if (!target.mkdir()) return false
            for (child in source.listFiles()) {
                await(control)
                val name = child.name ?: error("Provider returned an unnamed item")
                check(isSafeName(name)) { "Provider returned an unsafe item name" }
                val childTarget = uniqueTarget(target, name, Conflict.KEEP_BOTH) ?: error("Cannot create child")
                check(copySafNode(context, child, childTarget, control, onBytesCopied)) { "Could not copy " + name }
            }
            await(control)
        } else {
            val input = context.contentResolver.openInputStream(source.uri) ?: error("Cannot read source")
            input.use { src -> target.outputStream().use { dst ->
                val buffer = ByteArray(64 * 1024)
                while (true) { await(control); val count = src.read(buffer); if (count < 0) break; dst.write(buffer, 0, count); onBytesCopied(count.toLong()) }
                await(control)
                dst.flush()
                dst.fd.sync()
            } }
        }
        true
        } catch (_: Exception) { target.deleteRecursively(); false }
    }

    private fun resolveDocument(context: Context, location: StorageLocation.Saf): DocumentFile? =
        SafRepository.findByRelativePath(context, Uri.parse(location.treeUri), location.relativePath)

    private fun itemSize(context: Context?, location: StorageLocation, control: FileOps.TransferControl): Long {
        return when (location) {
            is StorageLocation.Local -> boundedLocalSizeEstimate(location.directory) { await(control) }
            is StorageLocation.Saf -> {
                val root = resolveDocument(requireNotNull(context) { "SAF operations require Android context" }, location)
                    ?: return 0L
                if (!root.isDirectory) return root.length().coerceAtLeast(0L)
                var total = 0L
                var visited = 0
                var truncated = false
                val queue = java.util.ArrayDeque<DocumentFile>()
                val seen = HashSet<String>()
                queue.addLast(root)
                while (queue.isNotEmpty() && visited < MAX_TRANSFER_SIZE_ESTIMATE_ENTRIES) {
                    await(control)
                    val item = queue.removeFirst()
                    if (!seen.add(item.uri.toString())) continue
                    visited++
                    if (item.isDirectory) {
                        for (child in item.listFiles()) {
                            await(control)
                            if (visited + queue.size >= MAX_TRANSFER_SIZE_ESTIMATE_ENTRIES ||
                                queue.size >= MAX_TRANSFER_SIZE_ESTIMATE_PENDING) {
                                truncated = true
                                break
                            }
                            if (child.uri.toString() !in seen) queue.addLast(child)
                        }
                    } else {
                        total = (total + item.length().coerceAtLeast(0L)).coerceAtLeast(total)
                    }
                }
                if (queue.isNotEmpty()) truncated = true
                if (truncated) 0L else total
            }
        }
    }

    private fun uniqueTarget(parent: File, name: String, policy: Conflict): File? {
        if (!isSafeName(name)) return null
        val target = File(parent, name)
        if (!target.exists()) return target
        if (policy == Conflict.SKIP) return null
        // Do not destroy an existing destination before the replacement copy is verified.
        if (policy == Conflict.REPLACE) return null
        return FileOps.uniqueName(parent, name)
    }

    private fun isSafeName(name: String): Boolean =
        name.isNotBlank() && name != "." && name != ".." && !name.contains('/') &&
            !name.contains('\\') && name.none { it.code < 32 }

    private fun externalStoragePath(context: Context, location: StorageLocation.Saf): File? {
        return runCatching {
            val tree = Uri.parse(location.treeUri)
            if (tree.authority != "com.android.externalstorage.documents") null
            else {
                val documentId = DocumentsContract.getTreeDocumentId(tree)
                val volume = documentId.substringBefore(':')
                val selected = documentId.substringAfter(':', "")
                val root = if (volume.equals("primary", true)) Environment.getExternalStorageDirectory()
                    else File("/storage", volume)
                File(root, listOf(selected, location.relativePath).filter { it.isNotBlank() }.joinToString("/")).canonicalFile
            }
        }.getOrNull()
    }

    private fun location(key: String): StorageLocation {
        return StorageLocation.fromStableKey(key) ?: run {
            require(!key.startsWith("saf:", ignoreCase = true) && !key.startsWith("local:", ignoreCase = true)) {
                "Invalid storage location key"
            }
            StorageLocation.Local(File(key))
        }
    }
    private fun await(control: FileOps.TransferControl) = control.awaitActive()
}