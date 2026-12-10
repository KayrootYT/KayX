package com.kayx.manager.data.filesystem

import android.content.Context
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Base64

/**
 * Small durable undo journal for completed local file operations.
 * Undo never overwrites an existing source and never deletes a copy whose content changed.
 */
class FileOperationJournal(private val directory: File, private val maxEntries: Int = 50) {
    init { require(maxEntries in 1..MAX_READ_ENTRIES) { "Undo journal entry limit is out of range" } }

    enum class Kind { MOVE, COPY, RENAME, BATCH_RENAME, TRASH, BATCH_TRASH, SAF_RENAME, SAF_MOVE }
    data class Entry(val kind: Kind, val source: String, val destination: String, val fingerprint: String)

    private val file = File(directory, "file-operations.undo")
    private val temp = File(directory, "file-operations.undo.tmp")

    @Synchronized fun entries(): List<Entry> = readEntries()

    @Synchronized fun recordMove(source: File, destination: File) =
        append(Entry(Kind.MOVE, source.absolutePath, destination.absolutePath, ""))

    /** Append a related move batch in one journal commit, avoiding partially recorded undo history. */
    @Synchronized fun recordMoves(moves: List<Pair<File, File>>) {
        require(moves.isNotEmpty()) { "Move journal batch is empty" }
        require(moves.size <= maxEntries) { "Move batch exceeds the undo journal capacity" }
        val entries = moves.map { (source, destination) ->
            require(source.isAbsolute && destination.isAbsolute && source.absolutePath != destination.absolutePath) {
                "Invalid move journal path"
            }
            Entry(Kind.MOVE, source.absolutePath, destination.absolutePath, "")
        }
        writeEntries((readEntries() + entries).takeLast(maxEntries))
    }

    @Synchronized fun recordRename(source: File, destination: File) =
        append(Entry(Kind.RENAME, source.absolutePath, destination.absolutePath, ""))

    /** Record a SAF rename using tree-scoped stable keys; no filesystem paths are fabricated. */
    @Synchronized fun recordSafRename(source: StorageLocation.Saf, destination: StorageLocation.Saf) {
        require(source.treeUri == destination.treeUri) { "SAF rename must stay inside one granted tree" }
        require(source.relativePath.substringBeforeLast('/', "") == destination.relativePath.substringBeforeLast('/', "")) {
            "SAF rename must stay in the same parent folder"
        }
        require(source.relativePath != destination.relativePath)
        append(Entry(Kind.SAF_RENAME, source.stableKey(), destination.stableKey(), ""))
    }

    /** Record one SAF move through the same all-or-nothing batch validation path. */
    @Synchronized fun recordSafMove(source: StorageLocation.Saf, destination: StorageLocation.Saf) =
        recordSafMoves(listOf(source to destination))

    /** Commit a completed SAF move batch in one durable journal replacement. */
    @Synchronized fun recordSafMoves(moves: List<Pair<StorageLocation.Saf, StorageLocation.Saf>>) {
        require(moves.isNotEmpty()) { "SAF move journal batch is empty" }
        require(moves.size <= maxEntries) { "SAF move batch exceeds the undo journal capacity" }
        val entries = moves.map { (source, destination) ->
            require(source.relativePath.isNotBlank() && destination.relativePath.isNotBlank() &&
                source.stableKey() != destination.stableKey()) { "Invalid SAF move journal path" }
            Entry(Kind.SAF_MOVE, source.stableKey(), destination.stableKey(), "")
        }
        require(entries.map { it.source }.distinct().size == entries.size &&
            entries.map { it.destination }.distinct().size == entries.size) { "Duplicate SAF move journal path" }
        writeEntries((readEntries() + entries).takeLast(maxEntries))
    }

    /** Persist a multi-rename as one journal commit; undo then restores items in reverse order. */
    @Synchronized fun recordRenames(renames: List<Pair<File, File>>) {
        require(renames.isNotEmpty()) { "Rename journal batch is empty" }
        require(renames.size <= maxEntries) { "Rename batch exceeds the undo journal capacity" }
        require(renames.all { (source, destination) ->
            source.isAbsolute && destination.isAbsolute && source.absolutePath != destination.absolutePath
        }) { "Invalid rename journal path" }
        // One journal record represents the whole two-phase rename. This is essential for
        // swaps/cycles, where undoing individual path pairs would collide with another item.
        val sources = encodePaths(renames.map { it.first.absolutePath })
        val destinations = encodePaths(renames.map { it.second.absolutePath })
        append(Entry(Kind.BATCH_RENAME, sources, destinations, ""))
    }

    @Synchronized fun recordTrash(recycleEntryId: String) = recordTrashes(listOf(recycleEntryId))

    /** Persist a whole recycle operation as one undo step and one durable journal replacement. */
    @Synchronized fun recordTrashes(recycleEntryIds: List<String>) {
        require(recycleEntryIds.isNotEmpty()) { "Trash journal batch is empty" }
        require(recycleEntryIds.size <= MAX_TRASH_BATCH) { "Trash batch exceeds the safe undo limit" }
        require(recycleEntryIds.distinct().size == recycleEntryIds.size &&
            recycleEntryIds.all(::isSafeRecycleEntryId)) { "Invalid recycle-bin batch" }
        append(Entry(Kind.BATCH_TRASH, "", encodeIds(recycleEntryIds), ""))
    }

    @Synchronized fun recordCopy(destination: File): Boolean {
        val value = fingerprint(destination) ?: return false
        append(Entry(Kind.COPY, "", destination.absolutePath, value))
        return true
    }

    @Synchronized fun undo(context: Context? = null): Result<Entry> = runCatching {
        val current = readEntries()
        val entry = current.lastOrNull() ?: error("Nothing to undo")
        val source = File(entry.source)
        val destination = File(entry.destination)
        if (entry.kind == Kind.SAF_MOVE) {
            undoSafMove(requireNotNull(context) { "SAF undo requires Android context" }, entry)
        } else if (entry.kind == Kind.SAF_RENAME) {
            undoSafRename(requireNotNull(context) { "SAF undo requires Android context" }, entry)
        } else if (entry.kind == Kind.TRASH) {
            RecycleBin.restoreById(entry.destination).getOrThrow()
        } else if (entry.kind == Kind.BATCH_TRASH) {
            decodeIds(entry.destination)
        } else if (entry.kind == Kind.BATCH_RENAME) {
            // The batch handler validates all source and destination paths together.
            require(entry.source.startsWith("b64:") && entry.destination.startsWith("b64:")) {
                "Invalid batch rename journal entry"
            }
        } else {
            require(destination.isAbsolute && destination.exists()) { "The affected item no longer exists" }
        }
        when (entry.kind) {
            Kind.SAF_RENAME, Kind.SAF_MOVE, Kind.TRASH -> Unit
            Kind.BATCH_TRASH -> RecycleBin.restoreBatchByIds(decodeIds(entry.destination)).getOrThrow()
            Kind.BATCH_RENAME -> undoBatchRename(entry)
            Kind.MOVE, Kind.RENAME -> {
                require(source.isAbsolute && !source.exists()) { "Original location is no longer available" }
                require(destination.canonicalFile != source.canonicalFile) { "Invalid undo path" }
                source.parentFile?.let { require(it.isDirectory || it.mkdirs()) { "Cannot recreate original folder" } }
                require(destination.renameTo(source)) { "Could not restore " + source.name }
            }
            Kind.COPY -> {
                require(fingerprint(destination) == entry.fingerprint) {
                    "Copied item changed since the operation; refusing to delete it"
                }
                require(FileOps.deleteTreeInterruptible(destination)) { "Could not remove copied item" }
            }
        }
        writeEntries(current.dropLast(1))
        entry
    }

    private fun undoSafMove(context: Context, entry: Entry) {
        val source = StorageLocation.fromStableKey(entry.source) as? StorageLocation.Saf
            ?: error("Invalid SAF move source")
        val destination = StorageLocation.fromStableKey(entry.destination) as? StorageLocation.Saf
            ?: error("Invalid SAF move destination")
        val sourceTree = Uri.parse(source.treeUri)
        val destinationTree = Uri.parse(destination.treeUri)
        require(SafRepository.hasWriteAccess(context, sourceTree)) { "Original SAF write permission was revoked" }
        require(SafRepository.hasWriteAccess(context, destinationTree)) { "Destination SAF write permission was revoked" }
        val sourceParentPath = source.relativePath.substringBeforeLast('/', "")
        val sourceName = source.relativePath.substringAfterLast('/')
        val sourceParent = SafRepository.findByRelativePath(context, sourceTree, sourceParentPath)
            ?.takeIf { it.isDirectory } ?: error("Original SAF folder is unavailable")
        require(sourceParent.findFile(sourceName) == null) { "Original SAF path already exists; refusing to overwrite it" }
        val moved = SafRepository.findByRelativePath(context, destinationTree, destination.relativePath)
            ?: error("Moved SAF item no longer exists")
        var sourceCleanupFailed = false
        SafRepository.moveDocumentToTree(
            context, moved.uri, sourceTree, sourceParentPath, sourceName,
            onSourceCleanupFailure = { sourceCleanupFailed = true }
        ) ?: error("Provider could not safely move the item back")
        check(!sourceCleanupFailed) {
            "Undo restored the original item, but could not remove the moved copy. Check both locations before retrying."
        }
        require(SafRepository.findByRelativePath(context, sourceTree, source.relativePath) != null) {
            "Provider did not restore the original SAF path"
        }
    }

    private fun undoSafRename(context: Context, entry: Entry) {
        val source = StorageLocation.fromStableKey(entry.source) as? StorageLocation.Saf
            ?: error("Invalid SAF undo source")
        val destination = StorageLocation.fromStableKey(entry.destination) as? StorageLocation.Saf
            ?: error("Invalid SAF undo destination")
        require(source.treeUri == destination.treeUri) { "The SAF tree changed" }
        val sourceParent = source.relativePath.substringBeforeLast('/', "")
        val destinationParent = destination.relativePath.substringBeforeLast('/', "")
        require(sourceParent == destinationParent) { "SAF rename undo cannot cross folders" }
        val tree = Uri.parse(source.treeUri)
        require(SafRepository.hasWriteAccess(context, tree)) { "SAF write permission was revoked" }
        val parent = SafRepository.findByRelativePath(context, tree, sourceParent)
            ?.takeIf { it.isDirectory } ?: error("Original SAF folder is unavailable")
        val originalName = source.relativePath.substringAfterLast('/')
        val renamedName = destination.relativePath.substringAfterLast('/')
        require(parent.findFile(originalName) == null) { "Original name already exists; refusing to overwrite it" }
        val current = parent.findFile(renamedName) ?: error("Renamed SAF item no longer exists")
        require(SafRepository.rename(context, current.uri, originalName) != null) {
            "The SAF provider refused to restore the original name"
        }
    }

    private fun append(entry: Entry) {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Undo journal operation cancelled")
        require(maxEntries > 0)
        require(entry.destination.isNotBlank())
        when (entry.kind) {
            Kind.SAF_RENAME, Kind.SAF_MOVE -> require(StorageLocation.fromStableKey(entry.source) is StorageLocation.Saf &&
                StorageLocation.fromStableKey(entry.destination) is StorageLocation.Saf)
            Kind.BATCH_RENAME -> require(entry.source.startsWith("b64:") && entry.destination.startsWith("b64:"))
            Kind.BATCH_TRASH -> require(entry.source.isEmpty() && decodeIds(entry.destination).isNotEmpty())
            Kind.TRASH -> require(isSafeRecycleEntryId(entry.destination))
            else -> {
                require(File(entry.destination).isAbsolute)
                if (entry.kind != Kind.COPY) require(entry.source.isNotBlank() && File(entry.source).isAbsolute)
            }
        }
        writeEntries((readEntries() + entry).takeLast(maxEntries))
    }

    /**
     * Binary, length-prefixed records avoid delimiter/empty-field ambiguity in the old
     * line-based journal. The reader retains support for journals written by earlier builds.
     */
    private fun readEntries(): List<Entry> {
        val backup = File(directory, "file-operations.undo.bak")

        fun readCandidate(candidate: File): List<Entry>? {
            if (!candidate.isFile || candidate.length() > MAX_JOURNAL_BYTES) return null
            val bytes = runCatching { candidate.readBytes() }.getOrNull() ?: return null
            return runCatching {
                val header = DataInputStream(ByteArrayInputStream(bytes))
                val magic = if (bytes.size >= 4) header.readInt() else 0
                if (magic == MAGIC) {
                    val version = header.readInt()
                    require(version == VERSION) { "Unsupported undo journal version" }
                    val count = header.readInt()
                    require(count in 0..MAX_READ_ENTRIES) { "Invalid undo journal entry count" }
                    buildList {
                        repeat(count) {
                            val kind = Kind.valueOf(header.readUTF())
                            val source = header.readUTF()
                            val destination = header.readUTF()
                            val fingerprint = header.readUTF()
                            if (isValidEntry(kind, source, destination)) {
                                add(Entry(kind, source, destination, fingerprint))
                            }
                        }
                    }.takeLast(maxEntries)
                } else {
                    readLegacyEntries(bytes)
                }
            }.getOrNull()
        }

        val primary = readCandidate(file)
        if (primary != null) {
            backup.delete()
            return primary
        }

        // A crash or interrupted replacement must not make a valid backup disappear
        // merely because the primary file exists but is corrupt or truncated.
        val recovered = readCandidate(backup) ?: return emptyList()
        if (file.exists()) file.delete()
        if (backup.renameTo(file)) return recovered
        return recovered
    }

    private fun readLegacyEntries(bytes: ByteArray): List<Entry>? =
        runCatching<List<Entry>> {
            require(bytes.isNotEmpty()) { "Empty undo journal" }
            val lines = String(bytes, Charsets.UTF_8).lineSequence().filter { it.isNotBlank() }.toList()
            require(lines.size <= MAX_READ_ENTRIES) { "Invalid legacy undo journal entry count" }
            lines.map { line ->
                val fields = line.split('\t', ignoreCase = false, limit = 4)
                require(fields.size == 4) { "Malformed legacy undo journal entry" }
                val kind = Kind.valueOf(fields[0])
                fun decode(value: String) = if (value == "-") "" else
                    String(Base64.getUrlDecoder().decode(value), Charsets.UTF_8)
                val source = decode(fields[1])
                val destination = decode(fields[2])
                val fingerprint = decode(fields[3])
                require(isValidEntry(kind, source, destination)) { "Invalid legacy undo journal entry" }
                Entry(kind, source, destination, fingerprint)
            }.takeLast(maxEntries)
        }.getOrNull()

    private fun isValidEntry(kind: Kind, source: String, destination: String): Boolean =
        destination.isNotBlank() &&
            ((kind == Kind.SAF_RENAME || kind == Kind.SAF_MOVE) && StorageLocation.fromStableKey(source) is StorageLocation.Saf && StorageLocation.fromStableKey(destination) is StorageLocation.Saf ||
                kind == Kind.BATCH_RENAME && source.startsWith("b64:") && destination.startsWith("b64:") ||
                kind == Kind.BATCH_TRASH && source.isEmpty() && runCatching { decodeIds(destination).isNotEmpty() }.getOrDefault(false) ||
                kind == Kind.TRASH && isSafeRecycleEntryId(destination) ||
                kind != Kind.TRASH && kind != Kind.BATCH_TRASH && kind != Kind.BATCH_RENAME && File(destination).isAbsolute) &&
            (kind == Kind.COPY || kind == Kind.TRASH || kind == Kind.BATCH_TRASH || kind == Kind.BATCH_RENAME || kind == Kind.SAF_RENAME || kind == Kind.SAF_MOVE ||
                source.isNotBlank() && File(source).isAbsolute)

    private fun encodePaths(paths: List<String>): String =
        "b64:" + paths.joinToString(".") {
            Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray(Charsets.UTF_8))
        }

    private fun encodeIds(ids: List<String>): String =
        "b64:" + ids.joinToString(".") {
            Base64.getUrlEncoder().withoutPadding().encodeToString(it.toByteArray(Charsets.UTF_8))
        }

    private fun decodeIds(value: String): List<String> {
        require(value.startsWith("b64:")) { "Invalid batch trash journal data" }
        val payload = value.removePrefix("b64:")
        require(payload.isNotEmpty()) { "Empty batch trash journal data" }
        return payload.split(".").map {
            String(Base64.getUrlDecoder().decode(it), Charsets.UTF_8).also { id ->
                require(isSafeRecycleEntryId(id)) { "Invalid recycle-bin entry in batch" }
            }
        }.also { require(it.size <= MAX_TRASH_BATCH && it.distinct().size == it.size) }
    }

    private fun decodePaths(value: String): List<String> {
        require(value.startsWith("b64:")) { "Invalid batch rename journal data" }
        val payload = value.removePrefix("b64:")
        require(payload.isNotEmpty()) { "Empty batch rename journal data" }
        return payload.split(".").map {
            String(Base64.getUrlDecoder().decode(it), Charsets.UTF_8).also { path ->
                require(File(path).isAbsolute) { "Invalid batch rename path" }
            }
        }
    }

    /** Restore a rename batch, including swaps, through a temporary staging phase. */
    private fun undoBatchRename(entry: Entry) {
        val sources = decodePaths(entry.source)
        val destinations = decodePaths(entry.destination)
        require(sources.size == destinations.size && sources.size in 1..maxEntries) {
            "Invalid batch rename journal size"
        }
        require(sources.distinct().size == sources.size && destinations.distinct().size == destinations.size) {
            "Duplicate path in batch rename journal"
        }
        val destinationSet = destinations.toSet()
        require(destinations.all { File(it).exists() }) { "A renamed item no longer exists" }
        require(sources.all { !File(it).exists() || it in destinationSet }) {
            "An original path has been recreated; refusing to overwrite it"
        }
        val staged = ArrayList<Pair<File, File>>()
        try {
            destinations.forEachIndexed { index, path ->
                val current = File(path)
                val temporary = File(current.parentFile, ".kayx-undo-rn-${System.nanoTime()}-$index")
                require(!temporary.exists() && current.renameTo(temporary)) {
                    "Could not stage renamed item: ${current.name}"
                }
                staged += temporary to File(sources[index])
            }
            staged.forEach { (temporary, original) ->
                original.parentFile?.let { require(it.isDirectory || it.mkdirs()) { "Cannot recreate original folder" } }
                require(temporary.renameTo(original)) { "Could not restore ${original.name}" }
            }
        } catch (failure: Throwable) {
            // Best-effort rollback: put restored originals back at their post-rename paths.
            staged.forEach { (temporary, original) ->
                if (original.exists() && !temporary.exists()) original.renameTo(temporary)
            }
            staged.forEachIndexed { index, (temporary, _) ->
                val renamed = File(destinations[index])
                if (temporary.exists() && !renamed.exists()) temporary.renameTo(renamed)
            }
            throw failure
        }
    }

    private fun writeEntries(entries: List<Entry>) {
        require(entries.size <= maxEntries)
        directory.mkdirs()
        val stream = FileOutputStream(temp)
        try {
            val output = DataOutputStream(stream)
            output.writeInt(MAGIC)
            output.writeInt(VERSION)
            output.writeInt(entries.size)
            entries.forEach { entry ->
                output.writeUTF(entry.kind.name)
                output.writeUTF(entry.source)
                output.writeUTF(entry.destination)
                output.writeUTF(entry.fingerprint)
            }
            output.flush()
            stream.fd.sync()
        } finally {
            stream.close()
        }

        require(temp.length() <= MAX_JOURNAL_BYTES) { "Undo journal exceeds the 16 MiB safety limit" }
        val backup = File(directory, "file-operations.undo.bak")
        backup.delete()
        val hadJournal = file.exists()
        if (hadJournal) require(file.renameTo(backup)) { "Could not preserve undo journal" }
        try {
            require(temp.renameTo(file)) { "Could not commit undo journal" }
            backup.delete()
        } catch (failure: Throwable) {
            if (hadJournal && backup.exists()) require(backup.renameTo(file)) { "Could not restore undo journal" }
            throw failure
        }
    }

    private fun fingerprint(target: File): String? {
        return try {
            require(target.exists())
            val digest = MessageDigest.getInstance("SHA-256")
            if (target.isFile) {
                digest.update("FILE".toByteArray(Charsets.UTF_8))
                FileInputStream(target).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException("Undo fingerprint cancelled")
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
            } else {
                digest.update("DIRECTORY".toByteArray(Charsets.UTF_8))
                val pending = ArrayDeque<File>()
                val items = ArrayList<File>()
                target.listFiles()?.forEach(pending::addLast)
                while (pending.isNotEmpty()) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException("Undo fingerprint cancelled")
                    val item = pending.removeLast()
                    items += item
                    if (item.isDirectory && !java.nio.file.Files.isSymbolicLink(item.toPath())) {
                        val children = item.listFiles() ?: error("Cannot read folder ${item.name}")
                        children.forEach(pending::addLast)
                    }
                }
                // Keep the exact relative-path ordering used by existing journal fingerprints.
                items.sortedBy { it.relativeTo(target).invariantSeparatorsPath }.forEach { item ->
                    if (Thread.currentThread().isInterrupted) throw InterruptedException("Undo fingerprint cancelled")
                    val relative = item.relativeTo(target).invariantSeparatorsPath
                    digest.update(relative.toByteArray(Charsets.UTF_8))
                    digest.update((if (item.isDirectory) 1 else 0).toByte())
                    if (item.isFile) {
                        FileInputStream(item).use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                if (Thread.currentThread().isInterrupted) throw InterruptedException("Undo fingerprint cancelled")
                                val count = input.read(buffer)
                                if (count < 0) break
                                digest.update(buffer, 0, count)
                            }
                        }
                    }
                }
            }
            val hex = "0123456789abcdef"
            buildString(64) {
                digest.digest().forEach { byte ->
                    val value = byte.toInt() and 0xff
                    append(hex[value ushr 4])
                    append(hex[value and 0x0f])
                }
            }
        } catch (cancelled: InterruptedException) {
            Thread.currentThread().interrupt()
            throw cancelled
        } catch (_: Throwable) {
            null
        }
    }

    private companion object {
        const val MAGIC = 0x4B58554A // KXUJ
        const val VERSION = 1
        const val MAX_READ_ENTRIES = 10_000
        const val MAX_TRASH_BATCH = 500
        const val MAX_JOURNAL_BYTES = 16L * 1024 * 1024
    }
}
