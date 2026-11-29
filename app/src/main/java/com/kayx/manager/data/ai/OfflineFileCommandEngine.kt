package com.kayx.manager.data.ai

import android.os.StatFs
import com.kayx.manager.data.filesystem.FileRepository
import com.kayx.manager.domain.model.FileItem
import com.kayx.manager.domain.model.SearchMode
import com.kayx.manager.domain.model.SortBy
import java.io.File
import java.util.Locale

/**
 * Deterministic, fully on-device command interpreter.
 * It intentionally exposes read-only operations only and never accepts filesystem paths.
 */
class OfflineFileCommandEngine(
    private val files: FileRepository = FileRepository()
) {
    data class Result(
        val message: String,
        val entries: List<FileItem> = emptyList(),
        val openTarget: FileItem? = null
    )

    suspend fun execute(command: String, currentFolder: File): Result {
        val input = command.trim().replace(Regex("\\s+"), " ")
        if (input.isEmpty()) return Result(helpText())
        if (!currentFolder.isDirectory || !currentFolder.canRead()) {
            return Result("Current folder is unavailable or not readable.")
        }

        val lower = input.lowercase(Locale.ROOT)
        return when {
            lower in setOf("help", "commands", "madad", "सहायता") ->
                Result(helpText())
            lower in setOf("list", "list files", "show files", "files", "फाइल दिखाओ", "फाइलें दिखाओ") -> {
                val entries = files.list(currentFolder, showHidden = false, sort = SortBy.NAME).take(MAX_RESULTS)
                Result("Current folder: ${currentFolder.name.ifBlank { currentFolder.path }} · ${entries.size} entries", entries)
            }
            lower == "storage info" || lower == "storage" || lower == "स्टोरेज जानकारी" -> {
                val stats = runCatching { StatFs(currentFolder.absolutePath) }.getOrNull()
                    ?: return Result("Storage information is unavailable for this folder.")
                val total = stats.totalBytes.coerceAtLeast(0L)
                val free = stats.availableBytes.coerceAtLeast(0L)
                Result("Storage: ${formatBytes(total)} total, ${formatBytes(free)} available, ${formatBytes((total - free).coerceAtLeast(0L))} used.")
            }
            lower.startsWith("search ") || lower.startsWith("find ") || lower.startsWith("खोजो ") || lower.startsWith("ढूंढो ") -> {
                val term = input.substringAfter(' ').trim()
                if (term.isBlank()) return Result("Search needs a filename or keyword. Example: search invoice")
                val found = files.search(
                    dir = currentFolder, query = term.take(MAX_QUERY),
                    showHidden = false, mode = SearchMode.CONTAINS, sort = SortBy.NAME
                ).take(MAX_RESULTS)
                Result("Found ${found.size} matches for “${term.take(MAX_QUERY)}”.", found)
            }
            lower.startsWith("find images") || lower.startsWith("find image") ||
                lower.startsWith("find photos") || lower.startsWith("images") -> byType(currentFolder, IMAGE_EXTENSIONS, "images")
            lower.startsWith("find videos") || lower.startsWith("find video") ||
                lower.startsWith("videos") -> byType(currentFolder, VIDEO_EXTENSIONS, "videos")
            lower.startsWith("find pdf") || lower.startsWith("pdf") -> byType(currentFolder, setOf("pdf"), "PDF files")
            lower.startsWith("find audio") || lower.startsWith("audio") ||
                lower.startsWith("find music") -> byType(currentFolder, AUDIO_EXTENSIONS, "audio files")
            lower.startsWith("open ") || lower.startsWith("खोलो ") -> {
                val name = input.substringAfter(' ').trim()
                if (name.isBlank()) return Result("Specify a filename to open.")
                val found = files.search(
                    dir = currentFolder, query = name.take(MAX_QUERY),
                    showHidden = false, mode = SearchMode.CONTAINS, sort = SortBy.NAME
                ).take(MAX_RESULTS)
                val exact = found.firstOrNull { it.name.equals(name, ignoreCase = true) }
                when {
                    exact != null -> Result("Ready to open: ${exact.name}", openTarget = exact)
                    found.size == 1 -> Result("One matching item found: ${found.first().name}", openTarget = found.first())
                    found.isNotEmpty() -> Result("Several matches found. Select the item to open.", found)
                    else -> Result("No matching file or folder found.")
                }
            }
            else -> Result("Command not recognized. Type “help” to see supported offline commands.")
        }
    }

    private suspend fun byType(folder: File, extensions: Set<String>, label: String): Result {
        val found = files.search(
            dir = folder, query = "*",
            showHidden = false, mode = SearchMode.CONTAINS,
            allowedExtensions = extensions, sort = SortBy.NAME
        ).take(MAX_RESULTS)
        return Result("Found ${found.size} $label.", found)
    }

    private fun helpText() = "Offline commands (no AI API): list files · search <name> · find images/videos/pdf/audio · open <filename> · storage info · help"

    private fun formatBytes(value: Long): String {
        if (value < 1024L) return "$value B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var amount = value.toDouble()
        var index = -1
        while (amount >= 1024.0 && index < units.lastIndex) { amount /= 1024.0; index++ }
        return String.format(Locale.ROOT, "%.1f %s", amount, units[index])
    }

    companion object {
        private const val MAX_RESULTS = 100
        private const val MAX_QUERY = 128
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "avif")
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v")
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "wav", "ogg", "opus", "flac", "aac")
    }
}
