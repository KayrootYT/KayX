package com.kayx.manager.feature.filebrowser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineDeviceAssistantIntentTest {
    @Test fun contactPermissionIsRequestedOnlyForNameBasedRecipients() {
        assertTrue(OfflineDeviceAssistant.requiresContactsPermission("Call Rahul"))
        assertTrue(OfflineDeviceAssistant.requiresContactsPermission("Rahul ko WhatsApp message bhejo"))
        assertFalse(OfflineDeviceAssistant.requiresContactsPermission("Call +919876543210"))
    }
}
