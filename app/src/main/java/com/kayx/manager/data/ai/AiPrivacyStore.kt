package com.kayx.manager.data.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Explicit-save-only memory; this store never observes conversations or files. */
class AiMemoryStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kayx_ai_private_memory", Context.MODE_PRIVATE)
    fun isEnabled() = prefs.getBoolean("memory_enabled", false)
    @Synchronized fun setEnabled(enabled: Boolean) {
        check(prefs.edit().putBoolean("memory_enabled", enabled).commit())
        if (!enabled) clear()
    }
    @Synchronized fun remember(key: String, value: String): Boolean {
        if (!isEnabled()) return false
        require(key.isNotBlank() && key.length <= 128 && value.isNotBlank() && value.length <= 2048)
        val all = readAll()
        all[key] = value
        while (all.size > 64) all.remove(all.keys.first())
        writeAll(all)
        return true
    }
    @Synchronized fun get(key: String): String? = if (isEnabled()) readAll()[key] else null
    @Synchronized fun entries(): Map<String, String> = if (isEnabled()) readAll().toMap() else emptyMap()
    @Synchronized fun delete(key: String) { val all = readAll(); all.remove(key); writeAll(all) }
    @Synchronized fun clear() { check(prefs.edit().remove("encrypted_memory").commit()) }

    private fun readAll(): LinkedHashMap<String, String> {
        val value = prefs.getString("encrypted_memory", null) ?: return linkedMapOf()
        return runCatching {
            val json = JSONObject(String(decrypt(Base64.decode(value, Base64.NO_WRAP)), Charsets.UTF_8))
            val result = linkedMapOf<String, String>()
            val keys = json.keys()
            while (keys.hasNext()) { val k = keys.next(); val v = json.optString(k); if (k.length <= 128 && v.length <= 2048) result[k] = v }
            result
        }.getOrElse { clear(); linkedMapOf() }
    }
    private fun writeAll(values: Map<String, String>) {
        if (values.isEmpty()) { clear(); return }
        val json = JSONObject()
        values.forEach { (k, v) -> json.put(k, v) }
        val encrypted = Base64.encodeToString(encrypt(json.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(prefs.edit().putString("encrypted_memory", encrypted).commit())
    }
    private fun encrypt(plain: ByteArray): ByteArray {
        require(plain.size <= 160 * 1024)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plain)
        return ByteBuffer.allocate(4 + cipher.iv.size + encrypted.size).putInt(cipher.iv.size).put(cipher.iv).put(encrypted).array()
    }
    private fun decrypt(packed: ByteArray): ByteArray {
        val b = ByteBuffer.wrap(packed); val n = b.int; require(n in 12..16 && b.remaining() > n)
        val iv = ByteArray(n).also(b::get); val data = ByteArray(b.remaining()).also(b::get)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return cipher.doFinal(data)
    }
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("kayx.ai.memory.v1", null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder("kayx.ai.memory.v1", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        return gen.generateKey()
    }
}

/** Checkpoint stores metadata only; no prompts, arguments or tool results are persisted. */
data class AiWorkflowCheckpoint(val workflowId: String, val requestId: String, val nextCallIndex: Int, val totalCalls: Int) {
    init {
        require(workflowId.isNotBlank() && workflowId.length <= 128 && requestId.isNotBlank() && requestId.length <= 128)
        require(totalCalls in 1..AiAgentOrchestrator.MAX_CALLS_HARD_LIMIT && nextCallIndex in 0..totalCalls)
    }
}

class AiWorkflowCheckpointStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("kayx_ai_workflows", Context.MODE_PRIVATE)
    @Synchronized fun save(c: AiWorkflowCheckpoint) {
        val plain = JSONObject().put("workflowId", c.workflowId).put("requestId", c.requestId)
            .put("nextCallIndex", c.nextCallIndex).put("totalCalls", c.totalCalls).toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plain)
        val packed = ByteBuffer.allocate(4 + cipher.iv.size + encrypted.size).putInt(cipher.iv.size).put(cipher.iv).put(encrypted).array()
        check(prefs.edit().putString("checkpoint", Base64.encodeToString(packed, Base64.NO_WRAP)).commit())
    }
    @Synchronized fun load(): AiWorkflowCheckpoint? {
        val encoded = prefs.getString("checkpoint", null) ?: return null
        return runCatching {
            val b = ByteBuffer.wrap(Base64.decode(encoded, Base64.NO_WRAP)); val n = b.int
            require(n in 12..16 && b.remaining() > n)
            val iv = ByteArray(n).also(b::get); val data = ByteArray(b.remaining()).also(b::get)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            val j = JSONObject(String(cipher.doFinal(data), Charsets.UTF_8))
            AiWorkflowCheckpoint(j.getString("workflowId"), j.getString("requestId"), j.getInt("nextCallIndex"), j.getInt("totalCalls"))
        }.getOrElse { clear(); null }
    }
    @Synchronized fun clear() { check(prefs.edit().remove("checkpoint").commit()) }
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey("kayx.ai.workflow.v1", null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(KeyGenParameterSpec.Builder("kayx.ai.workflow.v1", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setRandomizedEncryptionRequired(true).build())
        return gen.generateKey()
    }
}
