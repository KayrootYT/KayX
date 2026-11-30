package com.kayx.manager.feature.filebrowser

import android.content.Context
import android.net.Uri
import com.kayx.manager.data.filesystem.SafRepository
import com.kayx.manager.data.filesystem.StorageLocation
import com.kayx.manager.domain.model.FileItem
import java.io.File

/**
 * Narrow Android file API exposed to the offline assistant.
 * Commands can only resolve items already visible in the active File Manager pane;
 * raw model text is never treated as a filesystem path or shell command.
 */
internal object OfflineAssistantFileApi {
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
