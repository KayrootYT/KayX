package com.kayx.manager.data.filesystem

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineTransferRecoveryStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun record() = OfflineTransferRecoveryStore.Record(
        sources = listOf("local:/storage/emulated/0/Download/a.txt", "local:/storage/emulated/0/Download/b.txt"),
        destination = "local:/storage/emulated/0/Documents",
        moving = false,
        conflictPolicy = Conflict.KEEP_BOTH,
        state = OfflineTransferRecoveryStore.State.RUNNING,
        startedAtMillis = 123456789L
    )

    @Test fun persistsProgressAndMarksRunningOperationInterruptedAfterRestart() {
        val directory = temporaryFolder.newFolder()
        val store = OfflineTransferRecoveryStore(directory)
        assertTrue(store.begin(record()))
        assertTrue(store.updateProgress(1))
        assertTrue(store.updateProgress(0)) // stale callbacks must not move the checkpoint backwards
        assertEquals(1, store.load()!!.processedItems)
        assertTrue(store.updateProgress(99)) // clamp to the plan size
        assertEquals(2, store.load()!!.processedItems)
        assertTrue(store.updateProgress(1)) // monotonic even after an out-of-range callback

        val restored = OfflineTransferRecoveryStore(directory).markInterrupted()

        assertNotNull(restored)
        assertEquals(OfflineTransferRecoveryStore.State.INTERRUPTED, restored!!.state)
        assertEquals(2, restored.processedItems)
        assertEquals(2, restored.totalItems)
        assertEquals(record().sources, restored.sources)
    }

    @Test fun beginRefusesToOverwriteAnExistingRecoveryPlan() {
        val directory = temporaryFolder.newFolder()
        val store = OfflineTransferRecoveryStore(directory)
        val original = record()
        assertTrue(store.begin(original))

        val second = original.copy(
            sources = listOf("local:/storage/emulated/0/Download/other.txt"),
            destination = "local:/storage/emulated/0/Pictures",
            startedAtMillis = 987654321L,
            totalItems = 1
        )

        assertTrue(!store.begin(second))
        assertEquals(original.sources, store.load()!!.sources)
        assertEquals(original.destination, store.load()!!.destination)
        assertEquals(original.startedAtMillis, store.load()!!.startedAtMillis)
    }

    @Test fun explicitRetryAtomicallyReplacesOnlyAStaleRecoveryRecord() {
        val directory = temporaryFolder.newFolder()
        val store = OfflineTransferRecoveryStore(directory)
        assertTrue(store.begin(record()))
        assertTrue(store.markNeedsReview())

        val retrySources = listOf("local:/storage/emulated/0/Download/retry.txt")
        val retry = record().copy(
            sources = retrySources,
            startedAtMillis = 987654321L,
            processedItems = 0,
            totalItems = retrySources.size
        )
        assertTrue(store.replaceAfterExplicitRetry(retry))
        assertEquals(OfflineTransferRecoveryStore.State.RUNNING, store.load()!!.state)
        assertEquals(retry.sources, store.load()!!.sources)

        assertTrue(!store.replaceAfterExplicitRetry(record()))
        assertEquals(retry.sources, store.load()!!.sources)
    }

    @Test fun retainsNeedsReviewUntilExplicitlyCleared() {
        val directory = temporaryFolder.newFolder()
        val store = OfflineTransferRecoveryStore(directory)
        assertTrue(store.begin(record()))
        assertTrue(store.markNeedsReview())
        assertEquals(OfflineTransferRecoveryStore.State.NEEDS_REVIEW, store.load()!!.state)
        store.clear()
        assertNull(store.load())
    }

    @Test fun recoversValidBackupWhenPrimaryIsCorrupt() {
        val directory = temporaryFolder.newFolder()
        val store = OfflineTransferRecoveryStore(directory)
        assertTrue(store.begin(record()))
        val primary = File(directory, "offline-transfer-recovery.bin")
        val backup = File(directory, "offline-transfer-recovery.bin.bak")
        assertTrue(primary.renameTo(backup))
        primary.writeText("corrupt")

        val restored = store.load()

        assertNotNull(restored)
        assertEquals(record().sources, restored!!.sources)
        assertTrue(primary.isFile)
        assertTrue(!backup.exists())
    }

}
