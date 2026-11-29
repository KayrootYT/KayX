package com.kayx.manager.data.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceInsightRepositoryTest {
    @Test fun reportsOnlyExplicitSensitivePermissionIndicators() {
        val indicators = DeviceInsightRepository.sensitivePermissionIndicators(
            setOf("android.permission.CAMERA", "android.permission.READ_SMS", "android.permission.INTERNET")
        )
        assertEquals(listOf("Read SMS", "Camera"), indicators)
    }

    @Test fun ordinaryPermissionsDoNotProduceRiskIndicators() {
        assertTrue(DeviceInsightRepository.sensitivePermissionIndicators(
            setOf("android.permission.INTERNET", "android.permission.VIBRATE")
        ).isEmpty())
    }
}
