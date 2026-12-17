package com.kayx.manager.data.storage

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import android.content.Context
import android.net.Uri
import com.kayx.manager.data.filesystem.SafRepository
import com.kayx.manager.data.filesystem.StorageLocation
import java.util.ArrayDeque

internal class LimitedSnapshotOutputStream(
    output: java.io.OutputStream,
    private val limit: Long
) : java.io.FilterOutputStream(output) {
    private var written = 0L
    override fun write(value: Int) {
        check(written < limit) { "Inventory snapshot exceeds its safety limit" }
        out.write(value)
        written++
    }
    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        require(length >= 0 && written <= limit - length.toLong()) {
            "Inventory snapshot exceeds its safety limit"
        }
        out.write(buffer, offset, length)
        written += length
    }
}

/**
 * Bounded app-private snapshot of the last completed inventory.
 *
 * The snapshot contains paths and metadata only (never file contents). Local entries are
 * revalidated when loaded; SAF entries retain stable keys and must be re-resolved against
 * the currently persisted tree grant before any operation uses them.
 */
internal class OfflineStorageInventorySnapshotStore(private val directory: File) {
    private val primary = File(directory, FILE_NAME)
    private val backup = File(directory, "$FILE_NAME.bak")
    private val temp = File(directory, "$FILE_NAME.tmp")

    @Synchronized
    fun save(result: OfflineStorageInventory.Result): Boolean = runCatching {
        require(result.entries.size <= MAX_ENTRIES)
        directory.mkdirs()
        FileOutputStream(temp).use { stream ->
            val output = DataOutputStream(LimitedSnapshotOutputStream(stream, MAX_BYTES.toLong()))
            output.writeInt(MAGIC)
            output.writeInt(VERSION)
            output.writeInt(result.scannedRoots)
            output.writeInt(result.inaccessibleRoots)
            output.writeBoolean(result.truncated)
            output.writeInt(result.entries.size)
            result.entries.forEach { entry ->
                output.writeUTF(entry.key)
                output.writeUTF(entry.path)
                output.writeUTF(entry.name)
                output.writeLong(entry.size)
                output.writeLong(entry.modified)
                output.writeInt(entry.category?.ordinal ?: -1)
                output.writeBoolean(entry.saf)
            }
            output.flush()
            stream.fd.sync()
        }
        backup.delete()
        val hadPrimary = primary.exists()
        if (hadPrimary) check(primary.renameTo(backup)) { "Could not preserve previous inventory snapshot" }
        try {
            check(temp.renameTo(primary)) { "Could not commit inventory snapshot" }
            backup.delete()
        } catch (failure: Throwable) {
            if (hadPrimary && backup.exists()) check(backup.renameTo(primary)) { "Could not restore previous inventory snapshot" }
            throw failure
        }
        true
    }.getOrDefault(false)

    @Synchronized
    fun load(nowMillis: Long = System.currentTimeMillis()): OfflineStorageInventory.Result? {
        fun read(file: File): OfflineStorageInventory.Result? {
            if (!file.isFile || file.length() !in 1..MAX_BYTES.toLong()) return null
            return runCatching {
                DataInputStream(file.inputStream().buffered()).use { input ->
                    require(input.readInt() == MAGIC && input.readInt() == VERSION)
                    val roots = input.readInt().also { require(it >= 0) }
                    val inaccessible = input.readInt().also { require(it >= 0) }
                    val truncated = input.readBoolean()
                    val count = input.readInt().also { require(it in 0..MAX_ENTRIES) }
                    val entries = ArrayList<OfflineStorageInventory.Entry>(count)
                    repeat(count) {
                        val key = input.readUTF()
                        val path = input.readUTF()
                        val name = input.readUTF()
                        val size = input.readLong().also { require(it >= 0L) }
                        val modified = input.readLong().also { require(it >= 0L) }
                        val categoryOrdinal = input.readInt()
                        val category = if (categoryOrdinal == -1) null else
                            Category.values().getOrNull(categoryOrdinal) ?: error("Invalid inventory category")
                        val saf = input.readBoolean()
                        require(key.isNotBlank() && path.isNotBlank() && name.isNotBlank())
                        val valid = if (saf) {
                            StorageLocationValidation.isSafeSafKey(key)
                        } else {
                            val source = File(key)
                            runCatching {
                                source.isAbsolute && !java.nio.file.Files.isSymbolicLink(source.toPath()) &&
                                    source.canonicalPath == path && source.isFile && source.canRead() &&
                                    source.length() == size && source.lastModified() == modified
                            }.getOrDefault(false)
                        }
                        if (valid) entries += OfflineStorageInventory.Entry(key, path, name, size, modified, category, saf)
                    }
                    require(input.read() == -1) { "Trailing inventory snapshot data" }
                    val oldCutoff = nowMillis - DEFAULT_OLD_AGE_DAYS * 24L * 60L * 60L * 1000L
                    val large = entries.filter { it.size >= DEFAULT_LARGE_BYTES }.sortedByDescending { it.size }.take(100)
                    val old = entries.filter { it.modified in 1 until oldCutoff }.sortedBy { it.modified }.take(100)
                    OfflineStorageInventory.Result(
                        entries = entries,
                        largeFiles = large,
                        oldFiles = old,
                        duplicateCandidates = emptyList(),
                        duplicateGroups = emptyList(),
                        totalBytes = entries.sumOf { it.size },
                        scannedRoots = roots,
                        inaccessibleRoots = inaccessible,
                        truncated = truncated
                    )
                }
            }.getOrNull()
        }

        val loaded = read(primary)
        if (loaded != null) {
            backup.delete()
            return loaded
        }
        val recovered = read(backup) ?: return null
        primary.delete()
        if (backup.renameTo(primary)) return recovered
        return recovered
    }

    /**
     * Refreshes only source/destination parent subtrees after a File Manager mutation.
     * The bounded walk never triggers a whole-device scan.
     */
    @Synchronized
    fun syncAfterMutation(context: Context, sourceKeys: List<String>, destinationKey: String?, move: Boolean, recursiveDestination: Boolean = false): Boolean = runCatching {
        val previous = load() ?: return false
        fun locationOf(key: String): StorageLocation? = StorageLocation.fromStableKey(key)
            ?: if (!key.startsWith("saf:") && !key.startsWith("local:")) StorageLocation.Local(File(key)) else null
        val roots = linkedMapOf<String, Pair<StorageLocation, Boolean>>()
        fun parentOf(location: StorageLocation): StorageLocation? = when (location) {
            is StorageLocation.Local -> location.directory.parentFile?.let { StorageLocation.Local(it) }
            is StorageLocation.Saf -> StorageLocation.Saf(location.treeUri, location.relativePath.substringBeforeLast('/', ""))
        }
        sourceKeys.forEach { key -> locationOf(key)?.let(::parentOf)?.let { roots[it.stableKey()] = it to false } }
        destinationKey?.let(::locationOf)?.let { roots[it.stableKey()] = it to recursiveDestination }
        if (roots.isEmpty()) return true

        fun under(key: String, root: StorageLocation): Boolean {
            val entry = locationOf(key) ?: return false
            return when {
                entry is StorageLocation.Local && root is StorageLocation.Local ->
                    runCatching { entry.directory.canonicalPath == root.directory.canonicalPath ||
                        entry.directory.canonicalPath.startsWith(root.directory.canonicalPath.trimEnd(File.separatorChar) + File.separator) }.getOrDefault(false)
                entry is StorageLocation.Saf && root is StorageLocation.Saf && entry.treeUri == root.treeUri ->
                    entry.relativePath == root.relativePath || entry.relativePath.startsWith(root.relativePath.trimEnd('/') + "/")
                else -> false
            }
        }
        val movedRoots = if (move) sourceKeys.mapNotNull(::locationOf) else emptyList()
        val kept = previous.entries.filterNot { entry ->
            movedRoots.any { under(entry.key, it) } || roots.values.any { rootPair ->
                val entryLocation = locationOf(entry.key) ?: return@any false
                parentOf(entryLocation)?.stableKey() == rootPair.first.stableKey()
            }
        }.toMutableList()

        val refreshed = LinkedHashMap<String, OfflineStorageInventory.Entry>()
        var visitedFiles = 0
        var visitedDirectories = 0
        var truncated = false
        for ((root, recursive) in roots.values) {
            when (root) {
                is StorageLocation.Local -> {
                    val base = root.directory.canonicalFile
                    if (!base.isDirectory || !base.canRead()) continue
                    val queue = ArrayDeque<Pair<File, Int>>()
                    queue.add(base to 0)
                    val visited = HashSet<String>()
                    while (queue.isNotEmpty()) {
                        val (directory, depth) = queue.removeFirst()
                        val canonical = runCatching { directory.canonicalFile }.getOrNull() ?: continue
                        if (canonical.path != directory.absolutePath || !visited.add(canonical.path) ||
                            java.nio.file.Files.isSymbolicLink(directory.toPath())) continue
                        if (++visitedDirectories > MAX_REFRESH_DIRECTORIES) { truncated = true; break }
                        val children = runCatching {
                            java.nio.file.Files.newDirectoryStream(directory.toPath())
                        }.getOrNull()
                        if (children == null) {
                            truncated = true
                            break
                        }
                        children.use { stream ->
                            for (childPath in stream) {
                                if (java.nio.file.Files.isSymbolicLink(childPath)) continue
                                val child = childPath.toFile()
                                if (child.isDirectory) {
                                    if (recursive && depth < 24 && !(directory.name == "Android" && child.name in setOf("data", "obb"))) {
                                        if (!inventoryCanQueueDirectory(visitedDirectories, queue.size, MAX_REFRESH_DIRECTORIES)) {
                                            truncated = true
                                            break
                                        }
                                        queue.add(child to depth + 1)
                                    }
                                } else if (child.isFile && child.canRead()) {
                                    if (++visitedFiles > 5_000) { truncated = true; break }
                                    val path = runCatching { child.canonicalPath }.getOrNull() ?: continue
                                    val key = child.absolutePath
                                    refreshed[key] = OfflineStorageInventory.Entry(key, path, child.name, child.length().coerceAtLeast(0L),
                                        child.lastModified().coerceAtLeast(0L), Category.of(child.name), saf = false)
                                }
                            }
                        }
                        if (truncated) break
                    }
                }
                is StorageLocation.Saf -> {
                    val tree = Uri.parse(root.treeUri)
                    if (tree !in SafRepository.persistedTrees(context)) continue
                    val start = SafRepository.findByRelativePath(context, tree, root.relativePath)?.takeIf { it.isDirectory } ?: continue
                    data class PendingSafRefresh(val uri: Uri, val relative: String, val depth: Int, val name: String)
                    val queue = ArrayDeque<PendingSafRefresh>()
                    queue.add(PendingSafRefresh(start.uri, root.relativePath, 0, start.name ?: ""))
                    val visited = HashSet<String>()
                    while (queue.isNotEmpty()) {
                        val directory = queue.removeFirst()
                        if (!visited.add(directory.uri.toString())) continue
                        if (++visitedDirectories > MAX_REFRESH_DIRECTORIES) { truncated = true; break }
                        val complete = visitSafInventoryChildren(context, tree, directory.uri) { child ->
                            val name = child.name
                            if (name.isBlank() || name == "." || name == ".." || name.contains('/') || name.contains('\\')) {
                                true
                            } else {
                                val childPath = if (directory.relative.isBlank()) name else "${directory.relative}/$name"
                                if (child.isDirectory) {
                                    if (recursive && directory.depth < 24 &&
                                        !(directory.name == "Android" && name in setOf("data", "obb"))) {
                                        if (!inventoryCanQueueDirectory(visitedDirectories, queue.size, MAX_REFRESH_DIRECTORIES)) {
                                            truncated = true
                                            false
                                        } else {
                                            queue.add(PendingSafRefresh(child.uri, childPath, directory.depth + 1, name))
                                            true
                                        }
                                    } else true
                                } else {
                                    if (++visitedFiles > 5_000) {
                                        truncated = true
                                        false
                                    } else {
                                        val key = StorageLocation.Saf(root.treeUri, childPath).stableKey()
                                        refreshed[key] = OfflineStorageInventory.Entry(key, root.treeUri + "/" + childPath, name,
                                            child.size, child.modified, Category.of(name), saf = true)
                                        true
                                    }
                                }
                            }
                        }
                        if (!complete && !truncated) truncated = true
                        if (truncated) break
                    }
                }
            }
            if (truncated) break
        }
        val entries = (kept + refreshed.values).distinctBy { it.key }.take(MAX_ENTRIES)
        val oldCutoff = System.currentTimeMillis() - DEFAULT_OLD_AGE_DAYS * 24L * 60L * 60L * 1000L
        save(previous.copy(
            entries = entries,
            largeFiles = entries.filter { it.size >= DEFAULT_LARGE_BYTES }.sortedByDescending { it.size }.take(100),
            oldFiles = entries.filter { it.modified in 1 until oldCutoff }.sortedBy { it.modified }.take(100),
            duplicateCandidates = emptyList(),
            duplicateGroups = emptyList(),
            totalBytes = entries.sumOf { it.size },
            truncated = previous.truncated || truncated || entries.size >= MAX_ENTRIES
        ))
    }.getOrDefault(false)

    @Synchronized
    fun clear() {
        primary.delete()
        backup.delete()
        temp.delete()
    }

    private object StorageLocationValidation {
        fun isSafeSafKey(key: String): Boolean {
            val location = com.kayx.manager.data.filesystem.StorageLocation.fromStableKey(key)
                as? com.kayx.manager.data.filesystem.StorageLocation.Saf ?: return false
            return location.relativePath.split('/').none { it == "." || it == ".." || it.contains('\\') }
        }
    }

    private companion object {
        const val FILE_NAME = "offline-assistant-inventory.snapshot"
        const val MAGIC = 0x4B584953 // KXIS
        const val VERSION = 1
        const val MAX_ENTRIES = 50_000
        const val MAX_REFRESH_DIRECTORIES = 5_000
        const val MAX_BYTES = 16 * 1024 * 1024
        const val DEFAULT_LARGE_BYTES = 100L * 1024 * 1024
        const val DEFAULT_OLD_AGE_DAYS = 180L
    }
}
