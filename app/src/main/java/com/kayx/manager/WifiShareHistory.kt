package com.kayx.manager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class WifiShareHistoryEntry(
    val id: String,
    val path: String,
    val direction: String,
    val timestamp: Long,
    val size: Long,
    val success: Boolean
) {
    val name: String get() = File(path).name
}

internal class WifiShareHistoryStore(context: Context) {
    private val file = File(context.filesDir, "wifi-share-history.json")
    @Synchronized fun list(): List<WifiShareHistoryEntry> = runCatching {
        val array = JSONArray(file.takeIf { it.isFile }?.readText() ?: "[]")
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val path = item.optString("path")
            if (path.isBlank()) return@mapNotNull null
            WifiShareHistoryEntry(
                id = item.optString("id").ifBlank { UUID.randomUUID().toString() },
                path = path,
                direction = item.optString("direction", "received"),
                timestamp = item.optLong("timestamp"),
                size = item.optLong("size"),
                success = item.optBoolean("success", true)
            )
        }.sortedByDescending { it.timestamp }
    }.getOrDefault(emptyList())

    @Synchronized fun add(path: File, direction: String, success: Boolean = true) {
        val current = list().toMutableList()
        current.add(0, WifiShareHistoryEntry(
            id = UUID.randomUUID().toString(), path = path.absolutePath, direction = direction,
            timestamp = System.currentTimeMillis(), size = path.length(), success = success
        ))
        val array = JSONArray()
        current.take(500).forEach { entry ->
            array.put(JSONObject().put("id", entry.id).put("path", entry.path)
                .put("direction", entry.direction).put("timestamp", entry.timestamp)
                .put("size", entry.size).put("success", entry.success))
        }
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(array.toString())
        if (file.exists()) check(file.delete()) { "Could not replace transfer history" }
        check(temp.renameTo(file)) { "Could not save transfer history" }
    }

    @Synchronized fun updatePath(id: String, newFile: File) {
        val array = JSONArray()
        list().forEach { entry ->
            val updated = if (entry.id == id) entry.copy(path = newFile.absolutePath, size = newFile.length()) else entry
            array.put(JSONObject().put("id", updated.id).put("path", updated.path)
                .put("direction", updated.direction).put("timestamp", updated.timestamp)
                .put("size", updated.size).put("success", updated.success))
        }
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(array.toString())
        if (file.exists()) check(file.delete())
        check(temp.renameTo(file))
    }

    @Synchronized fun remove(id: String) {
        val array = JSONArray()
        list().filterNot { it.id == id }.forEach { entry ->
            array.put(JSONObject().put("id", entry.id).put("path", entry.path)
                .put("direction", entry.direction).put("timestamp", entry.timestamp)
                .put("size", entry.size).put("success", entry.success))
        }
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(array.toString())
        if (file.exists()) check(file.delete())
        check(temp.renameTo(file))
    }
}
