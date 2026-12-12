package com.kayx.manager

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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

internal class WifiShareHistoryStore private constructor(private val file: File) {
    constructor(context: Context) : this(File(context.filesDir, "wifi-share-history.json"))
    internal constructor(directory: File, useDirectory: Boolean = true) :
        this(File(directory, "wifi-share-history.json"))

    @Synchronized
    fun list(): List<WifiShareHistoryEntry> = runCatching {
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

    @Synchronized
    fun add(path: File, direction: String, success: Boolean = true) {
        require(direction == "sent" || direction == "received") { "Unknown transfer direction" }
        val current = list().toMutableList()
        current.add(
            0,
            WifiShareHistoryEntry(
                id = UUID.randomUUID().toString(),
                path = path.absolutePath,
                direction = direction,
                timestamp = System.currentTimeMillis(),
                size = path.length(),
                success = success
            )
        )
        write(current.take(MAX_ENTRIES))
    }

    @Synchronized
    fun updatePath(id: String, newFile: File) {
        val current = list()
        if (current.none { it.id == id }) return
        write(current.map { entry ->
            if (entry.id == id) entry.copy(path = newFile.absolutePath, size = newFile.length())
            else entry
        })
    }

    @Synchronized
    fun remove(id: String) {
        write(list().filterNot { it.id == id })
    }

    private fun write(entries: List<WifiShareHistoryEntry>) {
        file.parentFile?.let { check(it.isDirectory || it.mkdirs()) { "Could not create transfer history folder" } }
        val array = JSONArray()
        entries.take(MAX_ENTRIES).forEach { entry ->
            array.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("path", entry.path)
                    .put("direction", entry.direction)
                    .put("timestamp", entry.timestamp)
                    .put("size", entry.size)
                    .put("success", entry.success)
            )
        }
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(array.toString())
        try {
            try {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    private companion object {
        const val MAX_ENTRIES = 500
    }
}
