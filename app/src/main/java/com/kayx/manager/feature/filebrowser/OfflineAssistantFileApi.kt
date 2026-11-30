package com.kayx.manager.feature.filebrowser

import android.content.Context
import android.net.Uri
import com.kayx.manager.data.filesystem.SafRepository
import com.kayx.manager.data.filesystem.StorageLocation
import com.kayx.manager.domain.model.FileItem
import com.kayx.manager.data.storage.OfflineStorageInventory
import com.kayx.manager.data.storage.OfflineStorageInventorySnapshotStore
import java.io.File

/**
 * Narrow Android file API exposed to the offline assistant.
 * Commands can only resolve items already visible in the active File Manager pane;
 * raw model text is never treated as a filesystem path or shell command.
 */
internal object OfflineAssistantFileApi {
    data class Source(val key: String, val name: String, val isDirectory: Boolean, val isSaf: Boolean)

    /**
     * Resolve exact names from the current pane first, then the last saved inventory.
     * Inventory hits are revalidated against live file metadata and persisted SAF grants;
     * duplicate names are rejected instead of guessing.
     */
    fun resolveSource(context: Context, visibleItems: List<FileItem>, requestedName: String): Source? {
        val name = requestedName.trim()
        if (name.isBlank() || name.length > 255 || name == "." || name == ".." ||
            name.contains('/') || name.contains('\\\\') || name.any { it.code < 32 }) return null
        val visible = visibleItems.filter { it.name.equals(name, ignoreCase = true) }
        if (visible.size > 1) return null
        if (visible.size == 1) {
            val item = resolveVisibleItem(context, visibleItems, name) ?: return null
            return Source(item.path, item.name, item.isDir, StorageLocation.fromStableKey(item.path) is StorageLocation.Saf)
        }
        val inventory = OfflineStorageInventorySnapshotStore(context.applicationContext.filesDir).load() ?: return null
        val matches = inventory.entries.filter { it.name.equals(name, ignoreCase = true) }
        if (matches.size != 1) return null
        val entry = matches.single()
        return if (!entry.saf) {
            val file = File(entry.key)
            val valid = runCatching {
                file.isFile && file.canRead() && !java.nio.file.Files.isSymbolicLink(file.toPath()) &&
                    file.canonicalPath == entry.path && file.length() == entry.size && file.lastModified() == entry.modified
            }.getOrDefault(false)
            if (valid) Source(entry.key, entry.name, false, false) else null
        } else {
            val location = StorageLocation.fromStableKey(entry.key) as? StorageLocation.Saf ?: return null
            val tree = Uri.parse(location.treeUri)
            if (tree !in SafRepository.persistedTrees(context)) return null
            val document = SafRepository.findByRelativePath(context, tree, location.relativePath) ?: return null
            if (document.isFile && document.canRead() && document.length().coerceAtLeast(0L) == entry.size &&
                document.lastModified() == entry.modified) Source(entry.key, entry.name, false, true) else null
        }
    }

    fun canMutateSource(context: Context, source: Source): Boolean {
        return when (val location = StorageLocation.fromStableKey(source.key)
            ?: if (!source.key.startsWith("saf:") && !source.key.startsWith("local:")) StorageLocation.Local(File(source.key)) else null) {
            is StorageLocation.Local -> runCatching {
                val file = location.directory
                file.exists() && file.parentFile?.canWrite() == true &&
                    !java.nio.file.Files.isSymbolicLink(file.toPath())
            }.getOrDefault(false)
            is StorageLocation.Saf -> {
                val tree = Uri.parse(location.treeUri)
                if (tree !in SafRepository.persistedTrees(context) || !SafRepository.hasWriteAccess(context, tree)) return false
                SafRepository.findByRelativePath(context, tree, location.relativePath)?.let { it.exists() && it.canWrite() } == true
            }
            null -> false
        }
    }

    fun openSafSource(context: Context, source: Source): Boolean {
        val location = StorageLocation.fromStableKey(source.key) as? StorageLocation.Saf ?: return false
        val tree = Uri.parse(location.treeUri)
        if (tree !in SafRepository.persistedTrees(context)) return false
        val document = SafRepository.findByRelativePath(context, tree, location.relativePath) ?: return false
        return runCatching {
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(document.uri, document.type ?: "*/*")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun resolveVisibleItem(
        context: Context,
        visibleItems: List<FileItem>,
        requestedName: String,
        requireDirectory: Boolean? = null
    ): FileItem? {
        val name = requestedName.trim()
        if (name.isBlank() || name.length > 255 || name == "." || name == ".." ||
            name.contains('/') || name.contains('\\') || name.any { it.code < 32 }) return null
        val matches = visibleItems.filter { it.name.equals(name, ignoreCase = true) }
        if (matches.size != 1) return null
        val item = matches.single()
        if (requireDirectory != null && item.isDir != requireDirectory) return null
        val location = StorageLocation.fromStableKey(item.path) ?: if (!item.path.startsWith("saf:") && !item.path.startsWith("local:")) StorageLocation.Local(File(item.path)) else null
        return when (location) {
            is StorageLocation.Local -> {
                val file = location.directory
                val safe = runCatching {
                    !java.nio.file.Files.isSymbolicLink(file.toPath()) && file.exists()
                }.getOrDefault(false)
                item.takeIf { safe && file.canRead() }
            }
            is StorageLocation.Saf -> {
                val tree = Uri.parse(location.treeUri)
                if (tree !in SafRepository.persistedTrees(context)) return null
                val document = SafRepository.findByRelativePath(context, tree, location.relativePath) ?: return null
                item.takeIf { document.exists() && document.canRead() && document.isDirectory == item.isDir }
            }
            null -> null
        }
    }

    fun canMutateItem(context: Context, item: FileItem): Boolean {
        return when (val location = StorageLocation.fromStableKey(item.path)
            ?: if (!item.path.startsWith("saf:") && !item.path.startsWith("local:")) StorageLocation.Local(File(item.path)) else null) {
            is StorageLocation.Local -> runCatching {
                val file = location.directory
                file.exists() && file.canWrite() && file.parentFile?.canWrite() == true &&
                    !java.nio.file.Files.isSymbolicLink(file.toPath())
            }.getOrDefault(false)
            is StorageLocation.Saf -> {
                val tree = Uri.parse(location.treeUri)
                if (tree !in SafRepository.persistedTrees(context) || !SafRepository.hasWriteAccess(context, tree)) return false
                SafRepository.findByRelativePath(context, tree, location.relativePath)?.let { it.exists() && it.canWrite() } == true
            }
            null -> false
        }
    }

    fun isWritableDestination(context: Context, stableKey: String): Boolean {
        val location = StorageLocation.fromStableKey(stableKey) ?: if (!stableKey.startsWith("saf:") && !stableKey.startsWith("local:")) StorageLocation.Local(File(stableKey)) else null
        return when (location) {
            is StorageLocation.Local -> runCatching {
                val folder = location.directory
                folder.isDirectory && folder.canWrite() && !java.nio.file.Files.isSymbolicLink(folder.toPath())
            }.getOrDefault(false)
            is StorageLocation.Saf -> {
                val tree = Uri.parse(location.treeUri)
                tree in SafRepository.persistedTrees(context) &&
                    SafRepository.hasWriteAccess(context, tree) &&
                    SafRepository.findByRelativePath(context, tree, location.relativePath)?.isDirectory == true
            }
            null -> false
        }
    }
}
