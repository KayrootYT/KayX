package com.kayx.manager.data.storage

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlin.math.sqrt

/** Contract for a genuinely on-device text embedding model. Implementations must not use network I/O. */
interface OfflineEmbeddingProvider {
    /** Stable model/provider fingerprint; changing model weights must change this value. */
    val providerId: String
    suspend fun embed(text: String): FloatArray
}

/**
 * Bounded cosine-similarity index. Vectors are supplied by an OfflineEmbeddingProvider;
 * this class deliberately does not pretend lexical hashes are semantic embeddings.
 */
class OfflineVectorIndex(
    private val dimensions: Int,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES
) {
    data class Hit(val id: String, val score: Float)
    private data class Entry(val id: String, val vector: FloatArray)

    private val entries = LinkedHashMap<String, Entry>()

    init {
        require(dimensions in 8..4096)
        require(maxEntries in 1..20_000)
        require(maxBytes in 1_024L..64L * 1024 * 1024)
    }

    @Synchronized
    fun put(id: String, vector: FloatArray) {
        require(id.isNotBlank() && id.length <= 1024)
        require(vector.size == dimensions && vector.all { it.isFinite() })
        val normalized = normalize(vector) ?: throw IllegalArgumentException("Embedding vector cannot be zero.")
        if (!entries.containsKey(id) && entries.size >= maxEntries) {
            val oldest = entries.entries.iterator()
            if (oldest.hasNext()) { oldest.next(); oldest.remove() }
        }
        entries[id] = Entry(id, normalized)
        while (estimatedBytes() > maxBytes && entries.size > 1) {
            val oldest = entries.entries.iterator()
            oldest.next()
            oldest.remove()
        }
        require(estimatedBytes() <= maxBytes) { "Vector index storage budget is too small." }
    }

    @Synchronized
    fun search(query: FloatArray, limit: Int = 8): List<Hit> {
        require(query.size == dimensions && query.all { it.isFinite() })
        val normalized = normalize(query) ?: return emptyList()
        return entries.values.asSequence()
            .map { Hit(it.id, dot(normalized, it.vector)) }
            .sortedByDescending { it.score }
            .take(limit.coerceIn(1, 50))
            .toList()
    }

    /** Embed and store one text item; embedding inference remains cancellable through its provider. */
    suspend fun putText(id: String, text: String, provider: OfflineEmbeddingProvider) {
        require(text.isNotBlank() && text.length <= 120_000)
        put(id, provider.embed(text))
    }

    /** Embed a query with the same provider used to build this index. */
    suspend fun searchText(query: String, provider: OfflineEmbeddingProvider, limit: Int = 8): List<Hit> {
        require(query.isNotBlank() && query.length <= 8_000)
        return search(provider.embed(query), limit)
    }

    @Synchronized fun remove(id: String): Boolean = entries.remove(id) != null
    @Synchronized fun clear() = entries.clear()
    @Synchronized fun size(): Int = entries.size

    @Synchronized
    fun save(file: File) {
        val temp = File(file.parentFile, file.name + ".tmp")
        DataOutputStream(FileOutputStream(temp)).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(dimensions)
            out.writeInt(entries.size)
            entries.values.forEach { entry ->
                out.writeUTF(entry.id)
                entry.vector.forEach(out::writeFloat)
            }
            out.flush()
        }
        require(temp.length() <= maxBytes) { "Vector index exceeded its storage budget." }
        FileOutputStream(temp, true).use { it.fd.sync() }
        if (!temp.renameTo(file)) {
            file.delete()
            check(temp.renameTo(file)) { "Could not atomically save vector index." }
        }
    }

    @Synchronized
    fun load(file: File) {
        entries.clear()
        if (!file.isFile || file.length() !in 16..maxBytes) return
        runCatching {
            DataInputStream(FileInputStream(file)).use { input ->
                require(input.readInt() == MAGIC && input.readInt() == VERSION)
                require(input.readInt() == dimensions)
                val count = input.readInt()
                require(count in 0..maxEntries)
                repeat(count) {
                    val id = input.readUTF()
                    val vector = FloatArray(dimensions) { input.readFloat() }
                    require(id.isNotBlank() && vector.all { it.isFinite() })
                    entries[id] = Entry(id, normalize(vector) ?: error("Zero vector"))
                }
                require(input.available() == 0)
            }
        }.onFailure { entries.clear() }
    }

    private fun estimatedBytes(): Long = entries.values.sumOf { 2L + it.id.length * 3L + dimensions * 4L + 8L }
    private fun normalize(vector: FloatArray): FloatArray? {
        val norm = sqrt(vector.sumOf { it.toDouble() * it.toDouble() })
        if (!norm.isFinite() || norm <= 1e-12) return null
        return FloatArray(vector.size) { (vector[it] / norm).toFloat() }
    }
    private fun dot(a: FloatArray, b: FloatArray): Float = a.indices.sumOf { a[it].toDouble() * b[it].toDouble() }.toFloat()

    companion object {
        private const val MAGIC = 0x4B585649 // KXVI
        private const val VERSION = 1
        const val DEFAULT_MAX_ENTRIES = 5_000
        const val DEFAULT_MAX_BYTES = 8L * 1024 * 1024
    }
}
