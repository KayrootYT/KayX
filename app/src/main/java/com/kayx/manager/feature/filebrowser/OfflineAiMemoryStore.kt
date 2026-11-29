package com.kayx.manager.feature.filebrowser

import android.content.Context

/**
 * Small, explicit opt-in memory for KayX AI.
 *
 * Only facts the user deliberately phrases as a remember request are stored.
 * Data stays in the app-private SharedPreferences file and is bounded to avoid
 * unbounded growth. This is local storage, not encrypted storage.
 */
internal class OfflineAiMemoryStore(context: Context) {
    private val preferences = context.getSharedPreferences("kayx_ai_memory", Context.MODE_PRIVATE)

    fun readAll(): List<String> = preferences.getString(KEY_ITEMS, null)
        .orEmpty()
        .split(ITEM_SEPARATOR)
        .mapNotNull { it.trim().takeIf(String::isNotEmpty) }
        .takeLast(MAX_ITEMS)

    fun remember(raw: String): Boolean {
        val item = raw.replace(Regex("\\s+"), " ").trim().take(MAX_ITEM_CHARS)
        if (item.isBlank()) return false
        val current = readAll().filterNot { it.equals(item, ignoreCase = true) }
        val updated = (current + item).takeLast(MAX_ITEMS)
        preferences.edit().putString(KEY_ITEMS, updated.joinToString(ITEM_SEPARATOR)).apply()
        return true
    }

    fun clear() {
        preferences.edit().remove(KEY_ITEMS).apply()
    }

    fun promptContext(): String = readAll().takeIf(List<String>::isNotEmpty)
        ?.joinToString("\\n") { "- $it" }
        .orEmpty()

    private companion object {
        const val KEY_ITEMS = "explicit_memories"
        const val ITEM_SEPARATOR = "\\n"
        const val MAX_ITEMS = 24
        const val MAX_ITEM_CHARS = 300
    }
}

/** Returns text only for an explicit user request to save a memory. */
internal fun extractExplicitKayXMemoryRequest(input: String): String? {
    val normalized = input.trim().replace(Regex("\\s+"), " ")
    if (normalized.isEmpty() || normalized.length > 512) return null
    val prefixes = listOf(
        Regex("(?i)^remember(?: that)?\\s+"),
        Regex("(?i)^please remember(?: that)?\\s+"),
        Regex("(?i)^yaad rakhna(?: ki)?\\s+"),
        Regex("(?i)^yaad rakho(?: ki)?\\s+"),
        Regex("^याद रखना(?: कि)?\\s*"),
        Regex("^याद रखो(?: कि)?\\s*"),
        Regex("^मुझे याद रखना(?: कि)?\\s*")
    )
    val prefix = prefixes.firstOrNull { it.containsMatchIn(normalized) } ?: return null
    return normalized.replaceFirst(prefix, "").trim()
        .takeIf { it.isNotBlank() && it.length <= 300 }
}
