package com.kayx.manager.data.storage

import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineStorageScanCheckpointTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun roundTripsPendingDirectoriesAndLocalMetadata() {
        val root = temporaryFolder.newFolder("storage-root")
        val checkpoint = File(temporaryFolder.root, "scan.checkpoint")
        val pictureDir = File(root, "Pictures").apply { mkdirs() }
        val sourceFile = File(pictureDir, "photo.jpg").apply { writeText("photo") }
        val source = sourceFile.absolutePath
        val entry = OfflineStorageInventory.Entry(
            key = source,
            path = source,
            name = "photo.jpg",
            size = sourceFile.length(),
            modified = sourceFile.lastModified(),
            category = Category.IMAGES,
            saf = false
        )
        val state = OfflineStorageScanCheckpoint.State(
            root = root.canonicalPath,
            maxEntries = 50_000,
            maxDepth = 24,
            localComplete = false,
            pending = listOf(OfflineStorageScanCheckpoint.PendingDirectory(pictureDir.path, 1)),
            entries = listOf(entry)
        )

        OfflineStorageScanCheckpoint.saveFile(checkpoint, state)
        val restored = OfflineStorageScanCheckpoint.loadFile(checkpoint, root, 50_000, 24)

        assertNotNull(restored)
        assertEquals(state, restored)
    }

    @Test fun rejectsCheckpointForDifferentRootOrScanLimits() {
        val root = temporaryFolder.newFolder("root-a")
        val other = temporaryFolder.newFolder("root-b")
        val checkpoint = File(temporaryFolder.root, "scan.checkpoint")
        OfflineStorageScanCheckpoint.saveFile(
            checkpoint,
            OfflineStorageScanCheckpoint.State(root.canonicalPath, 50_000, 24, true, emptyList(), emptyList())
        )

        assertNull(OfflineStorageScanCheckpoint.loadFile(checkpoint, other, 50_000, 24))
        assertNull(OfflineStorageScanCheckpoint.loadFile(checkpoint, root, 10_000, 24))
        assertNull(OfflineStorageScanCheckpoint.loadFile(checkpoint, root, 50_000, 12))
    }

    @Test fun refusesOversizedOrMalformedCheckpoint() {
        val root = temporaryFolder.newFolder("root")
        val checkpoint = File(temporaryFolder.root, "scan.checkpoint")
        checkpoint.writeText("not-a-kayx-checkpoint")
        assertNull(OfflineStorageScanCheckpoint.loadFile(checkpoint, root, 50_000, 24))
        RandomAccessFile(checkpoint, "rw").use { it.setLength(64L * 1024 * 1024 + 1) }
        assertNull(OfflineStorageScanCheckpoint.loadFile(checkpoint, root, 50_000, 24))
    }
    @Test fun recoversValidBackupWhenPrimaryCheckpointIsCorrupt() {
        val root = temporaryFolder.newFolder("backup-root")
        val checkpoint = File(temporaryFolder.root, "scan.checkpoint")
        val state = OfflineStorageScanCheckpoint.State(
            root.canonicalPath, 50_000, 24, true, emptyList(), emptyList()
        )
        OfflineStorageScanCheckpoint.saveFile(checkpoint, state)
        val backup = File(temporaryFolder.root, "scan.checkpoint.bak")
        assertTrue(checkpoint.renameTo(backup))
        checkpoint.writeText("corrupt-primary")

        val restored = OfflineStorageScanCheckpoint.loadFile(checkpoint, root, 50_000, 24)

        assertEquals(state, restored)
        assertTrue(checkpoint.isFile)
        assertFalse(backup.exists())
    }

    @Test fun checkpointRejectsPendingAndEntryCountsBeyondScanBudget() {
        val root = temporaryFolder.newFolder("bounded-state-root")
        val checkpoint = File(temporaryFolder.root, "bounded.checkpoint")
        val state = OfflineStorageScanCheckpoint.State(
            root.canonicalPath,
            maxEntries = 1,
            maxDepth = 2,
            localComplete = false,
            pending = listOf(
                OfflineStorageScanCheckpoint.PendingDirectory(root.path, 0),
                OfflineStorageScanCheckpoint.PendingDirectory(root.path, 1)
            ),
            entries = emptyList()
        )
        assertFalse(OfflineStorageScanCheckpoint.saveFileSafely(checkpoint, state))
        assertFalse(checkpoint.exists())
    }

    @Test fun safeSaveReportsFailureWithoutThrowing() {
        val root = temporaryFolder.newFolder("safe-save-root")
        val blocker = File(temporaryFolder.root, "not-a-directory").apply { writeText("block") }
        val target = File(blocker, "scan.checkpoint")
        val state = OfflineStorageScanCheckpoint.State(
            root.canonicalPath, 50_000, 24, false, emptyList(), emptyList()
        )

        assertFalse(OfflineStorageScanCheckpoint.saveFileSafely(target, state))
    }

}
