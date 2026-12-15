package com.kayx.manager.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SettingsBackupTest {
    @Test fun decodesOnlySupportedNonSensitivePreferences() {
        val decoded = SettingsBackup.decode(
            """{"format":"kayx-settings","version":1,"settings":{"theme_mode":"DARK","show_hidden":true,"editor_font":16,"search_age":86400000}}"""
        )
        assertEquals("DARK", decoded["theme_mode"])
        assertEquals(true, decoded["show_hidden"])
        assertEquals(16, decoded["editor_font"])
        assertEquals(86400000L, decoded["search_age"])
    }

    @Test fun acceptsAndValidatesGlassMaterialPreference() {
        val decoded = SettingsBackup.decode(
            """{"format":"kayx-settings","version":1,"settings":{"liquid_glass_material":"TRANSPARENT"}}"""
        )
        assertEquals("TRANSPARENT", decoded["liquid_glass_material"])
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode("""{"format":"kayx-settings","version":1,"settings":{"liquid_glass_material":"INVISIBLE"}}""")
        }
    }

    @Test fun rejectsBrowserPathsAndCredentialLikeKeys() {
        val pathBackup = """{"format":"kayx-settings","version":1,"settings":{"browser_path":"/storage/emulated/0"}}"""
        val secretBackup = """{"format":"kayx-settings","version":1,"settings":{"network_password":"secret"}}"""
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(pathBackup) }
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode(secretBackup) }
    }

    @Test fun rejectsUnknownFormatVersionAndInvalidEnums() {
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode("""{"format":"other","version":1,"settings":{"show_hidden":true}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode("""{"format":"kayx-settings","version":99,"settings":{"show_hidden":true}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode("""{"format":"kayx-settings","version":1,"settings":{"theme_mode":"ROOT"}}""")
        }
    }

    @Test fun rejectsOutOfRangeAndFractionalValues() {
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode("""{"format":"kayx-settings","version":1,"settings":{"editor_font":99}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode("""{"format":"kayx-settings","version":1,"settings":{"hex_bytes":8.5}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode("""{"format":"kayx-settings","version":1,"settings":{"max_zoom":99.0}}""")
        }
    }

    @Test fun rejectsEmptyOversizedAndUnsupportedBackups() {
        assertThrows(IllegalArgumentException::class.java) { SettingsBackup.decode("") }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode("""{"format":"kayx-settings","version":1,"settings":{}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SettingsBackup.decode(" ".repeat(256 * 1024 + 1))
        }
    }
}
