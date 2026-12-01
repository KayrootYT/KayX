package com.kayx.manager.data.editor

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Properties

data class EditorDraft(
    val baseSha256: String,
    val updatedAtMillis: Long,
    val text: String
)

/** App-private, bounded and crash-resistant editor recovery drafts. */
object EditorDraftStore {
    const val MAX_DRAFT_BYTES = 5 * 1024 * 1024

    fun save(root: File, key: String, baseText: String, draftText: String, nowMillis: Long = System.currentTimeMillis()) {
        require(key.isNotBlank()) { "Draft key cannot be blank" }
        val bytes = draftText.toByteArray(Charsets.UTF_8)
        require(bytes.size <= MAX_DRAFT_BYTES) { "Editor draft exceeds the 5 MB recovery limit" }
        val directory = File(root, "editor-drafts")
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create editor recovery directory" }
        val id = keyHash(key)
        val content = File(directory, "$id.txt")
        val metadata = File(directory, "$id.properties")
        val contentTemp = File(directory, "$id.txt.tmp")
        val metadataTemp = File(directory, "$id.properties.tmp")
        try {
            FileOutputStream(contentTemp, false).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            val properties = Properties().apply {
                setProperty("baseSha256", sha256(baseText.toByteArray(Charsets.UTF_8)))
                setProperty("updatedAtMillis", nowMillis.coerceAtLeast(0L).toString())
            }
            FileOutputStream(metadataTemp, false).use { output ->
                properties.store(output, "KayX editor recovery draft")
                output.fd.sync()
            }
            Files.move(contentTemp.toPath(), content.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            Files.move(metadataTemp.toPath(), metadata.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } finally {
            contentTemp.delete()
            metadataTemp.delete()
        }
    }

    fun read(root: File, key: String): EditorDraft? {
        if (key.isBlank()) return null
        val directory = File(root, "editor-drafts")
        val id = keyHash(key)
        val content = File(directory, "$id.txt")
        val metadata = File(directory, "$id.properties")
        if (!content.isFile || !metadata.isFile || content.length() > MAX_DRAFT_BYTES) {
            if (content.exists() || metadata.exists()) clear(root, key)
            return null
        }
        return runCatching {
            val properties = Properties().apply { FileInputStream(metadata).use(::load) }
            val baseHash = properties.getProperty("baseSha256")?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }
                ?: error("Invalid editor draft metadata")
            val updated = properties.getProperty("updatedAtMillis")?.toLongOrNull()?.takeIf { it >= 0L }
                ?: error("Invalid editor draft timestamp")
            EditorDraft(baseHash, updated, content.readText(Charsets.UTF_8))
        }.getOrElse {
            clear(root, key)
            null
        }
    }

    fun clear(root: File, key: String) {
        if (key.isBlank()) return
        val directory = File(root, "editor-drafts")
        val id = keyHash(key)
        File(directory, "$id.txt").delete()
        File(directory, "$id.properties").delete()
        File(directory, "$id.txt.tmp").delete()
        File(directory, "$id.properties.tmp").delete()
    }

    fun matchesBase(draft: EditorDraft, currentText: String): Boolean =
        draft.baseSha256 == sha256(currentText.toByteArray(Charsets.UTF_8))

    private fun keyHash(key: String): String = sha256(key.toByteArray(Charsets.UTF_8))

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
