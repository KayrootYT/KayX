package com.kayx.manager.feature.filebrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineVoicePolicyTest {
    @Test fun androidBefore12DoesNotClaimOfflineRecognizerSupport() {
        assertEquals(
            "Offline voice requires Android 12 or newer. Text chat remains available.",
            offlineVoiceUnavailableReason(30, false)
        )
    }

    @Test fun missingOfflineLanguagePackFailsClosed() {
        assertEquals(
            "No on-device speech recognizer is available. Install an offline language pack or type instead.",
            offlineVoiceUnavailableReason(35, false)
        )
    }

    @Test fun availableOnDeviceRecognizerIsAccepted() {
        assertNull(offlineVoiceUnavailableReason(35, true))
    }
}
