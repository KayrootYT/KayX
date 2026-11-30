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
        .mapNotNull { it.trim().takeIf { it.isNotEmpty() } }
        .takeLast(MAX_ITEMS)

    fun remember(raw: String): Boolean {
        val item = raw.replace(Regex("\\s+"), " ").trim().take(MAX_ITEM_CHARS)
        if (item.isBlank()) return false
        val current = readAll().filterNot { it.equals(item, ignoreCase = true) }
        val updated = (current + item).takeLast(MAX_ITEMS)
        preferences.edit().putString(KEY_ITEMS, updated.joinToString(ITEM_SEPARATOR)).apply()
        return true
    }

    fun readCorrections(): List<String> = preferences.getString(KEY_CORRECTIONS, null)
        .orEmpty()
        .split(ITEM_SEPARATOR)
        .mapNotNull { it.trim().takeIf { value -> value.isNotEmpty() } }
        .takeLast(MAX_CORRECTIONS)

    fun addCorrection(raw: String): Boolean {
        val item = raw.replace(Regex("\\s+"), " ").trim().take(MAX_CORRECTION_CHARS)
        if (item.isBlank()) return false
        val current = readCorrections().filterNot { it.equals(item, ignoreCase = true) }
        preferences.edit().putString(KEY_CORRECTIONS, (current + item).takeLast(MAX_CORRECTIONS).joinToString(ITEM_SEPARATOR)).apply()
        return true
    }

    fun clear() {
        preferences.edit().remove(KEY_ITEMS).remove(KEY_CORRECTIONS).apply()
    }

    fun promptContext(): String = buildList {
        readAll().forEach { add("- User memory: $it") }
        readCorrections().forEach { add("- User correction to apply: $it") }
    }.joinToString("\n")

    private companion object {
        const val KEY_ITEMS = "explicit_memories"
        const val KEY_CORRECTIONS = "explicit_corrections"
        const val ITEM_SEPARATOR = "\u001E"
        const val MAX_ITEMS = 24
        const val MAX_ITEM_CHARS = 300
        const val MAX_CORRECTIONS = 16
        const val MAX_CORRECTION_CHARS = 400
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

/** Extracts a query only when the user explicitly asks to search the web. */
internal fun extractExplicitOnlineSearchQuery(input: String): String? {
    val normalized = input.trim().replace(Regex("\\s+"), " ")
    if (normalized.isEmpty() || normalized.length > 512) return null
    val prefixes = listOf(
        Regex("(?i)^google search(?: for)?\\s+"),
        Regex("(?i)^search google(?: for)?\\s+"),
        Regex("(?i)^search online(?: for)?\\s+"),
        Regex("(?i)^web search(?: for)?\\s+"),
        Regex("(?i)^internet par search(?: karo)?\\s+"),
        Regex("(?i)^google par search(?: karo)?\\s+"),
        Regex("^गूगल पर खोजो\\s*"),
        Regex("^इंटरनेट पर खोजो\\s*")
    )
    val prefix = prefixes.firstOrNull { it.containsMatchIn(normalized) } ?: return null
    return normalized.replaceFirst(prefix, "").trim()
        .takeIf { it.isNotBlank() && it.length <= 256 }
}

/** Stores a correction only when the user explicitly asks KayX to remember it. */
internal fun extractExplicitKayXCorrection(input: String): String? {
    val normalized = input.trim().replace(Regex("\\s+"), " ")
    if (normalized.isEmpty() || normalized.length > 600) return null
    val prefixes = listOf(
        Regex("(?i)^that was wrong,?\\s*remember this correction:?\\s*"),
        Regex("(?i)^remember this correction:?\\s*"),
        Regex("(?i)^correction to remember:?\\s*"),
        Regex("(?i)^save this correction:?\\s*"),
        Regex("(?i)^meri correction yaad rakhna:?\\s*"),
        Regex("^यह गलत था,?\\s*यह सुधार याद रखना:?\\s*"),
        Regex("^इस सुधार को याद रखना:?\\s*")
    )
    val prefix = prefixes.firstOrNull { it.containsMatchIn(normalized) } ?: return null
    return normalized.replaceFirst(prefix, "").trim()
        .takeIf { it.isNotBlank() && it.length <= 400 }
}
