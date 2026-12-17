package com.kayx.manager.feature.filebrowser

import org.junit.Assert.assertEquals
import org.junit.Test

class FileActionAnimationTest {
    @Test
    fun activeCourierPositionTracksAnimationPhaseNotTransferCompletion() {
        assertEquals(0.12f, fileActionCourierPosition(0.12f, complete = false), 0.0001f)
        assertEquals(0.78f, fileActionCourierPosition(0.78f, complete = false), 0.0001f)
        assertEquals(0f, fileActionCourierPosition(-1f, complete = false), 0.0001f)
        assertEquals(1f, fileActionCourierPosition(2f, complete = false), 0.0001f)
    }

    @Test
    fun completedCourierSettlesAtDestination() {
        assertEquals(1f, fileActionCourierPosition(0.2f, complete = true), 0.0001f)
    }
}
