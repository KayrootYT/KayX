package com.kayx.manager.data.filesystem

import com.kayx.manager.domain.model.FileItem
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.LinkedHashMap
import kotlin.math.sqrt

/**
 * Deterministic, bounded on-device vector index for file metadata.
 * This is an offline semantic approximation, not a neural embedding model.
 * File bodies are never read or persisted.
 */
class SemanticFileSearchIndex(
    private val indexFile: File,
    private val maxEntries: Int = MAX_INDEXED_ENTRIES
) {
    private data class VectorEntry(val modified: Long, val size: Long, val directory: Boolean, val vector: FloatArray)
    private val lock = Any()
    private val entries = object : LinkedHashMap<String, VectorEntry>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, VectorEntry>?): Boolean = size > maxEntries
    }
    private var loaded = false
    private var dirty = false

    init { require(maxEntries in 1..MAX_INDEXED_ENTRIES) }

    fun rank(candidates: List<FileItem>, query: String, maxResults: Int = 10_000,
             scannedEntries: Int = candidates.size, truncated: Boolean = false): FileSearchResult {
        val queryVector = vectorize(query)
        if (queryVector.none { it != 0f } || maxResults <= 0) return FileSearchResult(emptyList(), scannedEntries, truncated)
        val scored = synchronized(lock) {
            loadIfNeeded()
            candidates.take(MAX_CANDIDATES).mapNotNull { item ->
                val entry = entries[item.path]?.takeIf {
                    it.modified == item.modified && it.size == item.size && it.directory == item.isDir
                } ?: VectorEntry(item.modified, item.size, item.isDir,
                    vectorize(item.name + " " + item.path.substringBeforeLast('/') + " " + item.name.substringAfterLast('.', ""))
                ).also { entries[item.path] = it; dirty = true }
                val score = cosine(queryVector, entry.vector)
                if (score > MIN_SCORE) item to score else null
            }.sortedWith(compareByDescending<Pair<FileItem, Float>> { it.second }.thenBy { it.first.name.lowercase() })
        }
        synchronized(lock) { if (dirty) persist() }
        return FileSearchResult(scored.take(maxResults.coerceAtMost(MAX_CANDIDATES)).map { it.first },
            scannedEntries, truncated || candidates.size > MAX_CANDIDATES || scored.size > maxResults)
    }

    private fun loadIfNeeded() {
        if (loaded) return
        loaded = true
        if (!indexFile.isFile || indexFile.length() !in 12L..MAX_INDEX_BYTES) return
        runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(indexFile))).use { input ->
                require(input.readInt() == MAGIC && input.readInt() == VERSION)
                val count = input.readInt()
                require(count in 0..maxEntries)
                repeat(count) {
                    val path = input.readUTF()
                    require(path.isNotBlank() && path.length <= MAX_PATH_CHARS)
                    val modified = input.readLong()
                    val size = input.readLong()
                    val directory = input.readBoolean()
                    val vector = FloatArray(VECTOR_DIMENSIONS) {
                        input.readFloat().also { value -> require(value.isFinite() && value in -1f..1f) }
                    }
                    entries[path] = VectorEntry(modified, size, directory, vector)
                }
                require(input.read() == -1)
            }
        }.onFailure { entries.clear(); runCatching { indexFile.delete() } }
    }

    private fun persist() {
        dirty = false
        runCatching {
            indexFile.parentFile?.mkdirs()
            val temp = File(indexFile.parentFile, indexFile.name + ".tmp")
            FileOutputStream(temp).use { stream ->
                DataOutputStream(BufferedOutputStream(stream)).use { output ->
                    output.writeInt(MAGIC); output.writeInt(VERSION); output.writeInt(entries.size)
                    entries.forEach { (path, entry) ->
                        output.writeUTF(path.take(MAX_PATH_CHARS))
                        output.writeLong(entry.modified); output.writeLong(entry.size); output.writeBoolean(entry.directory)
                        entry.vector.forEach(output::writeFloat)
                    }
                    output.flush()
                    stream.fd.sync()
                }
            }
            runCatching {
                Files.move(temp.toPath(), indexFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }.getOrElse {
                Files.move(temp.toPath(), indexFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }.onFailure { dirty = true }
    }

    private fun vectorize(value: String): FloatArray {
        val vector = FloatArray(VECTOR_DIMENSIONS)
        TOKEN_REGEX.findAll(value.lowercase()).forEach { match ->
            val raw = match.value
            val token = when {
                raw.length > 4 && raw.endsWith("ies") -> raw.dropLast(3) + "y"
                raw.length > 3 && raw.endsWith("s") && !raw.endsWith("ss") -> raw.dropLast(1)
                else -> raw
            }
            addFeature(vector, token, 1f)
            conceptGroups.firstOrNull { token in it }?.filterNot { it == token }?.forEach { addFeature(vector, it, CONCEPT_WEIGHT) }
            if (token.length >= 4) ("^" + token + "$").windowed(3).forEach { addFeature(vector, "g:" + it, NGRAM_WEIGHT) }
            when (token) {
                in IMAGE_EXTENSIONS -> addFeature(vector, "photo image picture", CONCEPT_WEIGHT)
                in VIDEO_EXTENSIONS -> addFeature(vector, "video movie film", CONCEPT_WEIGHT)
                in AUDIO_EXTENSIONS -> addFeature(vector, "audio music song", CONCEPT_WEIGHT)
                in DOCUMENT_EXTENSIONS -> addFeature(vector, "document text notes", CONCEPT_WEIGHT)
            }
        }
        val norm = sqrt(vector.sumOf { it.toDouble() * it.toDouble() }).toFloat()
        if (norm > 0f) for (i in vector.indices) vector[i] /= norm
        return vector
    }

    private fun addFeature(vector: FloatArray, feature: String, weight: Float) {
        val hash = feature.hashCode()
        val index = (hash and Int.MAX_VALUE) % VECTOR_DIMENSIONS
        val sign = if ((hash ushr 8) and 1 == 0) 1f else -1f
        vector[index] += sign * weight
    }

    private fun cosine(a: FloatArray, b: FloatArray): Float {
        var dot = 0f
        for (i in a.indices) dot += a[i] * b[i]
        return dot.coerceIn(-1f, 1f)
    }

    companion object {
        const val VECTOR_DIMENSIONS = 256
        const val MAX_CANDIDATES = 10_000
        const val MAX_INDEXED_ENTRIES = 2_000
        const val MAX_INDEX_BYTES = 32L * 1024 * 1024
        const val MAX_PATH_CHARS = 4_096
        const val MIN_SCORE = 0.025f
        private const val MAGIC = 0x4B585649
        private const val VERSION = 1
        private const val CONCEPT_WEIGHT = 0.55f
        private const val NGRAM_WEIGHT = 0.18f
        private val TOKEN_REGEX = Regex("[\\p{L}\\p{N}]{2,}")
        private val conceptGroups = listOf(
            setOf("photo", "photos", "picture", "pictures", "image", "images", "फोटो", "तस्वीर"),
            setOf("holiday", "vacation", "trip", "travel", "यात्रा", "छुट्टी"),
            setOf("video", "videos", "movie", "movies", "film", "films", "वीडियो"),
            setOf("audio", "music", "song", "songs", "track", "tracks", "गाना", "संगीत"),
            setOf("document", "documents", "file", "files", "text", "notes", "पत्र", "दस्तावेज"),
            setOf("download", "downloads", "saved", "received", "डाउनलोड"),
            setOf("backup", "backups", "archive", "archives", "restore", "बैकअप"),
            setOf("folder", "directory", "folders", "directories", "फ़ोल्डर")
        )
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "bmp")
        private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "mov", "webm", "avi", "3gp")
        private val AUDIO_EXTENSIONS = setOf("mp3", "m4a", "wav", "ogg", "opus", "flac", "aac")
        private val DOCUMENT_EXTENSIONS = setOf("pdf", "txt", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx")
    }
}
