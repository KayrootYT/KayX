package com.kayx.manager.feature.filebrowser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineAiModelPolicyTest {
    @Test fun validatesGgufMagicHeader() {
        assertTrue(OfflineAiModelPolicy.hasGgufMagic(byteArrayOf(0x47, 0x47, 0x55, 0x46)))
        assertFalse(OfflineAiModelPolicy.hasGgufMagic(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
        assertFalse(OfflineAiModelPolicy.hasGgufMagic(byteArrayOf(0x47, 0x47, 0x55)))
    }

    @Test fun ramPreflightHasFloorAndScalesWithModelSize() {
        val floor = 1_500_000_000L
        assertEquals(floor, OfflineAiModelPolicy.minimumAvailableRamBytes(256L * 1024L * 1024L))
        assertEquals(2_512L * 1024L * 1024L, OfflineAiModelPolicy.minimumAvailableRamBytes(2_000L * 1024L * 1024L))
    }
}
