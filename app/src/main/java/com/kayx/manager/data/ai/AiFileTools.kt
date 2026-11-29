package com.kayx.manager.data.ai

import android.content.Context
import com.kayx.manager.data.filesystem.FileRepository
import com.kayx.manager.data.filesystem.StorageLocation
import com.kayx.manager.data.filesystem.StorageLocationRepository
import com.kayx.manager.domain.model.SearchMode
import com.kayx.manager.domain.model.SortBy
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * Read-only KayX file tools scoped to the folder currently selected by the user.
 *
 * The model cannot supply filesystem paths or SAF URIs. The caller supplies the active
 * browser location, and the registry still enforces the explicit ai.file.read permission.
 */
class AiFileTools(
    context: Context,
    private val currentLocation: suspend () -> StorageLocation?,
    private val files: FileRepository = FileRepository(),
    private val locations: StorageLocationRepository = StorageLocationRepository()
) {
    private val appContext = context.applicationContext

    fun registeredTools(): List<KayXAiTool> = listOf(ListCurrentFolder(), SearchCurrentFolder())

    private inner class ListCurrentFolder : KayXAiTool {
        override val spec = AiToolSpec(
            name = "list_current_folder",
            description = "List up to 100 entries in the folder currently open in KayX. Read-only; does not accept paths.",
            parameters = emptyMap(),
            required = emptySet(),
            access = AiToolAccess.READ_ONLY,
            requiredPermission = FILE_READ_PERMISSION,
            timeoutMs = 15_000L
        )

        override suspend fun execute(arguments: Map<String, Any?>, context: AiToolExecutionContext): String {
            val location = currentLocation() ?: return resultError("No folder is currently open")
            val entries = locations.list(appContext, location, showHidden = false, sort = SortBy.NAME).take(MAX_ENTRIES)
            return encodeEntries(entries, entries.size == MAX_ENTRIES)
        }
    }

    private inner class SearchCurrentFolder : KayXAiTool {
        override val spec = AiToolSpec(
            name = "search_current_folder",
            description = "Search file and folder names below the folder currently open in KayX. Searches at most 2,000 local results; read-only and path-scoped.",
            parameters = mapOf("query" to AiArgumentType.Text(maxLength = 128)),
            required = setOf("query"),
            access = AiToolAccess.READ_ONLY,
            requiredPermission = FILE_READ_PERMISSION,
            timeoutMs = 30_000L
        )

        override suspend fun execute(arguments: Map<String, Any?>, context: AiToolExecutionContext): String {
            val query = (arguments["query"] as? String)?.trim().orEmpty()
            if (query.isEmpty()) return resultError("Search query is empty")
            val location = currentLocation() ?: return resultError("No folder is currently open")
            val matches = when (location) {
                is StorageLocation.Local -> {
                    if (!location.directory.isDirectory || !location.directory.canRead()) {
                        return resultError("The current folder is not readable")
                    }
                    files.search(
                        dir = location.directory,
                        query = query,
                        showHidden = false,
                        mode = SearchMode.CONTAINS,
                        sort = SortBy.NAME
                    ).take(MAX_ENTRIES)
                }
                is StorageLocation.Saf -> locations.searchSaf(
                    context = appContext,
                    location = location,
                    query = query,
                    showHidden = false,
                    sort = SortBy.NAME,
                    mode = SearchMode.CONTAINS,
                    maxResults = MAX_ENTRIES,
                    maxDepth = MAX_DEPTH,
                    maxScannedEntries = MAX_SCANNED_ENTRIES
                )
            }
            return encodeEntries(matches, matches.size == MAX_ENTRIES)
        }
    }

    private fun encodeEntries(entries: List<com.kayx.manager.domain.model.FileItem>, possiblyTruncated: Boolean): String {
        val json = JSONObject()
            .put("count", entries.size)
            .put("possibly_truncated", possiblyTruncated)
            .put("entries", JSONArray().apply {
                entries.forEach { entry ->
                    put(JSONObject()
                        .put("name", entry.name.take(255))
                        .put("type", if (entry.isDir) "folder" else "file")
                        .put("size_bytes", entry.size.coerceAtLeast(0L))
                        .put("modified_epoch_ms", entry.modified.coerceAtLeast(0L)))
                }
            })
        return json.toString()
    }

    private fun resultError(message: String) = JSONObject()
        .put("error", message.take(160))
        .toString()

    companion object {
        const val FILE_READ_PERMISSION = "ai.file.read"
        private const val MAX_ENTRIES = 100
        private const val MAX_DEPTH = 32
        private const val MAX_SCANNED_ENTRIES = 20_000
    }
}
