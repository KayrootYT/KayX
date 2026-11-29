package com.kayx.manager.data.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AiWorkflowCheckpointTest {
    @Test fun rejectsInvalidCheckpointBounds() {
        assertThrows(IllegalArgumentException::class.java) { AiWorkflowCheckpoint("w", "r", 5, 4) }
        assertThrows(IllegalArgumentException::class.java) { AiWorkflowCheckpoint("w", "r", 0, 9) }
    }
    @Test fun retainsOnlyBoundedResumeMetadata() {
        val c = AiWorkflowCheckpoint("workflow", "request", 2, 4)
        assertEquals(2, c.nextCallIndex)
        assertEquals(4, c.totalCalls)
    }
}
