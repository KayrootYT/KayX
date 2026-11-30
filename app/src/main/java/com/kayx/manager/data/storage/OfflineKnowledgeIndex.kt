package com.kayx.manager.data.storage

import android.content.Context
import android.net.Uri
import com.kayx.manager.data.filesystem.SafRepository
import com.kayx.manager.data.filesystem.StorageLocation
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * User-triggered, on-device content index built from KayX's last completed inventory.
 * Only bounded text-capable documents are read; all content remains in app-private storage.
 */
object OfflineKnowledgeIndex {
    data class SearchHit(val name: String, val path: String, val snippet: String, val score: Int)
    data class BuildResult(val indexedDocuments: Int, val skippedDocuments: Int, val chunks: Int)

    private data class Chunk(val key: String, val path: String, val name: String,
        val size: Long, val modified: Long, val text: String)

    private const val INDEX_FILE = "offline-knowledge-index.bin"
    private const val MAGIC = 0x4B584B49 // KXKI
    private const val VERSION = 1
    private const val MAX_DOCUMENTS = 300
    private const val MAX_DOCUMENT_BYTES = 2L * 1024 * 1024
    private const val MAX_TOTAL_SOURCE_BYTES = 64L * 1024 * 1024
    private const val MAX_TEXT_CHARS_PER_DOCUMENT = 80_000
    private const val MAX_TOTAL_INDEX_CHARS = 3_000_000
    private const val MAX_CHUNKS_PER_DOCUMENT = 32
    private const val CHUNK_CHARS = 1_200
    private const val CHUNK_OVERLAP = 160
    private const val MAX_INDEX_BYTES = 16L * 1024 * 1024
    private val supported = setOf("pdf", "txt", "md", "csv", "log", "json", "xml", "html", "htm")

    /** Reuses unchanged chunks and extracts only new/changed documents. */
    suspend fun buildFromLastInventory(
        context: Context,
        onProgress: (completed: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): BuildResult {
        val app = context.applicationContext
        val inventory = OfflineStorageInventorySnapshotStore(app.filesDir).load()
            ?: error("No completed storage inventory. Run KayX 'scan storage' first.")
        PDFBoxResourceLoader.init(app)
        val previous = load(app).groupBy { it.key }
        val candidates = inventory.entries.asSequence()
            .filter { it.size in 1..MAX_DOCUMENT_BYTES && extension(it.name) in supported }
            .sortedByDescending { it.modified }
            .take(MAX_DOCUMENTS).toList()
        val chunks = ArrayList<Chunk>()
        var indexed = 0
        var skipped = 0
        var sourceBytes = 0L
        var totalChars = 0
        for ((candidateIndex, entry) in candidates.withIndex()) {
            currentCoroutineContext().ensureActive()
            onProgress(candidateIndex + 1, candidates.size, entry.name)
            val old = previous[entry.key].orEmpty()
            val reusable = old.takeIf { previousChunks ->
                val first = previousChunks.firstOrNull()
                first != null && first.size == entry.size && first.modified == entry.modified &&
                    isStillCurrent(app, first) && previousChunks.all { it.size == entry.size && it.modified == entry.modified }
            }
            val pieces = if (reusable != null) {
                reusable.map { it.text }
            } else {
                if (sourceBytes + entry.size > MAX_TOTAL_SOURCE_BYTES || totalChars >= MAX_TOTAL_INDEX_CHARS) {
                    skipped++
                    continue
                }
                currentCoroutineContext().ensureActive()
                val extracted = runCatching { extractText(app, entry) }.getOrNull()?.take(MAX_TEXT_CHARS_PER_DOCUMENT)?.trim().orEmpty()
                currentCoroutineContext().ensureActive()
                if (extracted.isBlank()) { skipped++; continue }
                sourceBytes += entry.size
                chunk(extracted)
            }
            val remaining = (MAX_TOTAL_INDEX_CHARS - totalChars).coerceAtLeast(0)
            val bounded = pieces.take(MAX_CHUNKS_PER_DOCUMENT).map { it.take(CHUNK_CHARS) }
                .takeWhile { totalChars + it.length <= MAX_TOTAL_INDEX_CHARS && it.length <= remaining }
            if (bounded.isEmpty()) { skipped++; continue }
            bounded.forEach { chunks += Chunk(entry.key, entry.path, entry.name, entry.size, entry.modified, it) }
            totalChars += bounded.sumOf { it.length }
            indexed++
        }
        save(app, chunks)
        return BuildResult(indexed, skipped, chunks.size)
    }

    fun search(context: Context, query: String, limit: Int = 4): List<SearchHit> {
        val terms = tokenize(query).distinct()
        if (terms.isEmpty()) return emptyList()
        val app = context.applicationContext
        val validity = HashMap<String, Boolean>()
        return load(app).asSequence()
            .filter { chunk -> validity.getOrPut(chunk.path) { isStillCurrent(app, chunk) } }
            .mapNotNull { chunk ->
                val score = score(query, chunk.text, chunk.name)
                if (score == 0) null else SearchHit(chunk.name, chunk.path, makeSnippet(chunk.text, terms), score)
            }
            .sortedByDescending { it.score }
            .distinctBy { it.path }
            .take(limit.coerceIn(1, 8))
            .toList()
    }

    fun indexedChunkCount(context: Context): Int = load(context.applicationContext).size

    /** Compact metadata facts from the last completed inventory, independent of content indexing. */
    fun inventoryContext(context: Context, query: String): String {
        val inventory = OfflineStorageInventorySnapshotStore(context.applicationContext.filesDir).load()
            ?: return "No completed phone storage inventory is available yet. Run 'scan storage' in KayX."
        val grouped = inventory.entries.groupingBy { it.category?.label ?: "Other" }.eachCount()
        val terms = tokenize(query).filter { it.length >= 3 }.distinct()
        val matches = if (terms.isEmpty()) emptyList() else inventory.entries.asSequence()
            .filter { entry ->
                val haystack = (entry.name + " " + entry.path).lowercase(Locale.ROOT)
                terms.any { it in haystack }
            }
            .sortedByDescending { it.modified }.take(8).toList()
        val capacity = StorageScanner.deviceStorage()
        return buildString {
            append("Last completed storage inventory (metadata only; may be stale until rescanned): ")
            append(inventory.entries.size).append(" files; roots scanned=").append(inventory.scannedRoots)
            append("; inaccessible roots=").append(inventory.inaccessibleRoots)
            append("; entry limit reached=").append(inventory.truncated).append(". ")
            append("Inventory file-size total=").append(formatBytes(inventory.totalBytes)).append(". ")
            if (capacity != null) {
                append("Shared storage capacity=").append(formatBytes(capacity.first))
                append("; currently free=").append(formatBytes(capacity.second)).append(". ")
            }
            append("Category counts: ")
            append(grouped.entries.sortedBy { it.key }.joinToString(", ") { "${it.key}=${it.value}" })
            if (matches.isNotEmpty()) {
                append(". Matching filenames/paths: ")
                append(matches.joinToString("; ") { "${it.name} [${formatBytes(it.size)}] — ${it.path}" })
            }
        }
    }

    fun clear(context: Context) {
        val file = File(context.applicationContext.filesDir, INDEX_FILE)
        file.delete()
        File(file.parentFile, "$INDEX_FILE.tmp").delete()
    }

    internal fun score(query: String, content: String, name: String): Int {
        val terms = tokenize(query).distinct()
        val contentTerms = tokenize(content).toSet()
        val nameTerms = tokenize(name).toSet()
        return terms.sumOf { term -> (if (term in contentTerms) 2 else 0) + (if (term in nameTerms) 3 else 0) }
    }

    private fun extractText(context: Context, entry: OfflineStorageInventory.Entry): String {
        val input = openEntry(context, entry) ?: return ""
        return input.use { stream ->
            if (extension(entry.name) == "pdf") {
                PDDocument.load(stream).use { document ->
                    PDFTextStripper().apply {
                        startPage = 1
                        endPage = minOf(document.numberOfPages, 40)
                    }.getText(document)
                }
            } else {
                stream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val output = StringBuilder()
                    val buffer = CharArray(4096)
                    while (output.length < MAX_TEXT_CHARS_PER_DOCUMENT) {
                        val count = reader.read(buffer, 0, minOf(buffer.size, MAX_TEXT_CHARS_PER_DOCUMENT - output.length))
                        if (count < 0) break
                        output.append(buffer, 0, count)
                    }
                    output.toString()
                }
            }
        }
    }

    private fun openEntry(context: Context, entry: OfflineStorageInventory.Entry): java.io.InputStream? {
        if (!entry.saf) {
            val file = File(entry.key)
            if (!file.isFile || !file.canRead() || file.length() != entry.size ||
                file.lastModified() != entry.modified ||
                runCatching { java.nio.file.Files.isSymbolicLink(file.toPath()) }.getOrDefault(true)) return null
            return file.inputStream()
        }
        return runCatching {
            val location = StorageLocation.fromStableKey(entry.key) as? StorageLocation.Saf
                ?: error("Invalid SAF inventory key")
            val tree = Uri.parse(location.treeUri)
            check(tree in SafRepository.persistedTrees(context)) { "SAF permission is no longer available" }
            val document = SafRepository.findByRelativePath(context, tree, location.relativePath)
                ?.takeIf { it.isFile && it.length() == entry.size && it.lastModified() == entry.modified }
                ?: error("SAF document changed or is no longer available")
            context.contentResolver.openInputStream(document.uri)
        }.getOrNull()
    }

    private fun isStillCurrent(context: Context, chunk: Chunk): Boolean {
        if (chunk.key.startsWith("/")) {
            val file = File(chunk.key)
            return file.isFile && file.canRead() && file.length() == chunk.size &&
                file.lastModified() == chunk.modified &&
                runCatching { !java.nio.file.Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)
        }
        return runCatching {
            val location = StorageLocation.fromStableKey(chunk.key) as? StorageLocation.Saf ?: return false
            val tree = Uri.parse(location.treeUri)
            if (tree !in SafRepository.persistedTrees(context)) return false
            val doc = SafRepository.findByRelativePath(context, tree, location.relativePath) ?: return false
            doc.isFile && doc.length() == chunk.size && doc.lastModified() == chunk.modified
        }.getOrDefault(false)
    }

    private fun save(context: Context, chunks: List<Chunk>) {
        val file = File(context.filesDir, INDEX_FILE)
        val temp = File(context.filesDir, "$INDEX_FILE.tmp")
        val bytes = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(MAGIC); out.writeInt(VERSION); out.writeInt(chunks.size)
                chunks.forEach {
                    out.writeUTF(it.key); out.writeUTF(it.path); out.writeUTF(it.name)
                    out.writeLong(it.size); out.writeLong(it.modified); out.writeUTF(it.text)
                }
            }
            buffer.toByteArray()
        }
        require(bytes.size <= MAX_INDEX_BYTES) { "Knowledge index exceeded its 16 MiB safety limit." }
        FileOutputStream(temp).use { out -> out.write(bytes); out.fd.sync() }
        if (!temp.renameTo(file)) {
            file.delete()
            check(temp.renameTo(file)) { "Could not save the local knowledge index." }
        }
    }

    private fun load(context: Context): List<Chunk> {
        val file = File(context.filesDir, INDEX_FILE)
        if (!file.isFile || file.length() !in 1..MAX_INDEX_BYTES) return emptyList()
        return runCatching {
            DataInputStream(ByteArrayInputStream(file.readBytes())).use { input ->
                require(input.readInt() == MAGIC && input.readInt() == VERSION)
                val count = input.readInt().also { require(it in 0..(MAX_DOCUMENTS * MAX_CHUNKS_PER_DOCUMENT)) }
                val result = ArrayList<Chunk>(count)
                repeat(count) {
                    val key = input.readUTF(); val path = input.readUTF(); val name = input.readUTF()
                    val size = input.readLong().also { require(it >= 0) }
                    val modified = input.readLong().also { require(it >= 0) }
                    val text = input.readUTF()
                    require(key.isNotBlank() && path.isNotBlank() && name.isNotBlank())
                    result += Chunk(key, path, name, size, modified, text)
                }
                require(input.available() == 0)
                result
            }
        }.getOrDefault(emptyList())
    }

    private fun chunk(text: String): List<String> {
        val result = ArrayList<String>()
        var start = 0
        while (start < text.length && result.size < MAX_CHUNKS_PER_DOCUMENT) {
            val end = minOf(text.length, start + CHUNK_CHARS)
            result += text.substring(start, end)
            if (end == text.length) break
            start = end - CHUNK_OVERLAP
        }
        return result
    }

    private fun tokenize(text: String): List<String> =
        Regex("[\\p{L}\\p{N}]{2,}").findAll(text.lowercase(Locale.ROOT)).map { it.value }.toList()

    private fun makeSnippet(text: String, terms: List<String>): String {
        val lower = text.lowercase(Locale.ROOT)
        val first = terms.map { lower.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
        val start = (first - 100).coerceAtLeast(0)
        val end = minOf(text.length, start + 360)
        return (if (start > 0) "…" else "") + text.substring(start, end).replace(Regex("\\s+"), " ").trim() +
            if (end < text.length) "…" else ""
    }

    private fun extension(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
}
