package com.kayx.manager.data.settings

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

/**
 * Portable settings-only backup. Deliberately excludes bookmarks, browser paths, SAF grants,
 * credentials, private-space data and transfer journals because those may contain sensitive
 * locations, permissions or secrets that must not be copied to an arbitrary JSON file.
 */
object SettingsBackup {
    private const val FORMAT = "kayx-settings"
    private const val VERSION = 1
    private const val MAX_BACKUP_CHARS = 256 * 1024

    private val booleanKeys = setOf(
        "icons_3d", "folder_icons", "show_hidden", "dual_pane", "dual_tabs",
        "confirm_delete", "operation_sounds", "syntax", "editor_backup", "html_js",
        "editor_wrap", "editor_completion", "editor_smooth", "bookmarks_top", "recycle_bin"
    )
    private val stringKeys = setOf(
        "theme_mode", "accent", "design_theme", "bg_style", "backend", "default_sort", "open_defaults", "search_mode", "liquid_glass_material"
    )
    private val intKeys = setOf("editor_font", "hex_bytes", "html_tap")
    private val longKeys = setOf("search_age")
    private val floatKeys = setOf("max_zoom")
    private val allowedKeys = booleanKeys + stringKeys + intKeys + longKeys + floatKeys

    fun export(context: Context): String {
        val prefs = context.applicationContext.getSharedPreferences("kayx_settings", Context.MODE_PRIVATE)
        val settings = JSONObject()
        prefs.all.toSortedMap().forEach { (key, value) ->
            if (key in allowedKeys && value != null) settings.put(key, value)
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("settings", settings)
            .toString(2)
    }

    fun restore(context: Context, json: String): Int {
        val values = decode(json)
        val prefs = context.applicationContext.getSharedPreferences("kayx_settings", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        values.forEach { (key, value) ->
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is String -> editor.putString(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                else -> error("Unsupported setting type")
            }
        }
        check(editor.commit()) { "Could not save restored settings" }
        return values.size
    }

    internal fun decode(json: String): Map<String, Any> {
        require(json.length in 1..MAX_BACKUP_CHARS) { "Settings backup is empty or too large" }
        val root = JSONObject(json)
        require(root.optString("format") == FORMAT) { "This is not a KayX settings backup" }
        require(root.optInt("version", -1) == VERSION) { "Unsupported KayX settings backup version" }
        val settings = root.optJSONObject("settings") ?: throw IllegalArgumentException("Settings section is missing")
        val result = LinkedHashMap<String, Any>()
        val keys = settings.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            require(key in allowedKeys) { "Unsupported or sensitive setting: $key" }
            val raw = settings.get(key)
            val value: Any = when (key) {
                in booleanKeys -> raw as? Boolean ?: throw IllegalArgumentException("Invalid value for $key")
                in stringKeys -> (raw as? String)?.also { validateString(key, it) }
                    ?: throw IllegalArgumentException("Invalid value for $key")
                in intKeys -> (raw as? Number)?.let { number -> number.toDouble().takeIf { it.isFinite() && it % 1.0 == 0.0 && it in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble() }?.toInt() }?.also { validateInt(key, it) }
                    ?: throw IllegalArgumentException("Invalid value for $key")
                in longKeys -> (raw as? Number)?.let { number -> number.toDouble().takeIf { it.isFinite() && it % 1.0 == 0.0 && it >= 0.0 && it < Long.MAX_VALUE.toDouble() }?.toLong() }?.also { require(it >= 0L) }
                    ?: throw IllegalArgumentException("Invalid value for $key")
                in floatKeys -> (raw as? Number)?.toFloat()?.also { require(it.isFinite() && it in 2f..16f) }
                    ?: throw IllegalArgumentException("Invalid value for $key")
                else -> throw IllegalArgumentException("Unsupported setting: $key")
            }
            result[key] = value
        }
        require(result.isNotEmpty()) { "Backup contains no supported settings" }
        return result
    }

    private fun validateString(key: String, value: String) {
        val allowed = when (key) {
            "theme_mode" -> setOf("SYSTEM", "LIGHT", "DARK", "AMOLED")
            "accent" -> setOf("BLUE", "PURPLE", "GREEN", "ORANGE", "PINK")
            "design_theme" -> setOf("LIQUID_GLASS", "NOTHING_MATRIX", "TITANIUM_LUXURY", "AURORA_GLASS", "CRYSTAL_LIGHT", "AMOLED_PRO")
            "liquid_glass_material" -> setOf("LIGHT", "DARK", "TRANSPARENT", "CLEAR")
            "bg_style" -> setOf("OFF", "GLOW", "AURORA", "ORBS", "CUBES")
            "backend" -> setOf("ROOT", "SHIZUKU")
            "default_sort" -> setOf("NAME", "TYPE", "SIZE", "DATE")
            "search_mode" -> setOf("CONTAINS", "EXACT", "REGEX")
            else -> null
        }
        if (allowed != null) require(value in allowed) { "Invalid value for $key" }
        if (key == "open_defaults") require(value.length <= 32 * 1024 && value.lines().all { it.length <= 1024 }) {
            "Invalid open-with settings"
        }
    }

    private fun validateInt(key: String, value: Int) {
        when (key) {
            "editor_font" -> require(value in 10..24)
            "hex_bytes" -> require(value in setOf(4, 8, 12))
            "html_tap" -> require(value in 0..2)
        }
    }
}
