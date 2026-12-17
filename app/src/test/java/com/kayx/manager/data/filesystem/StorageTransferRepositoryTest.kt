package com.kayx.manager.data.filesystem

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageTransferRepositoryTest {
    @Test fun uniqueNameRespectsReservedTargetsForSameNamedSources() {
        val root = createTempDir(prefix = "kayx-reserved-target-")
        try {
            val reserved = linkedSetOf<String>()
            val first = FileOps.uniqueName(root, "report.txt", reserved)
            reserved += first.absolutePath
            val second = FileOps.uniqueName(root, "report.txt", reserved)
            reserved += second.absolutePath
            val third = FileOps.uniqueName(root, "report.txt", reserved)
            reserved += third.absolutePath
            assertEquals("report.txt", first.name)
            assertEquals("report (1).txt", second.name)
            assertEquals("report (2).txt", third.name)
            assertEquals(3, reserved.size)
        } finally { root.deleteRecursively() }
    }


    @Test
    fun skipConflictIsReportedWithoutCountingCopiedBytes() {
        val base = createTempDir(prefix = "kayx-storage-skip-")
        try {
            val sourceDir = File(base, "source").apply { mkdirs() }
            val destination = File(base, "destination").apply { mkdirs() }
            val source = File(sourceDir, "same.txt").apply { writeText("new payload") }
            val existing = File(destination, source.name).apply { writeText("keep existing") }
            val progress = mutableListOf<Long>()

            val result = StorageTransferRepository().transfer(
                context = null,
                sourceKeys = listOf(StorageLocation.Local(source).stableKey()),
                destinationKey = StorageLocation.Local(destination).stableKey(),
                move = false,
                policy = Conflict.SKIP,
                control = FileOps.TransferControl(),
                onProgress = { _, _, _, copied, _ -> progress += copied }
            ).getOrThrow()

            assertEquals(0, result.completed)
            assertEquals(1, result.skipped)
            assertTrue(result.failed.isEmpty())
            assertEquals("keep existing", existing.readText())
            assertTrue(source.exists())
            assertEquals(0L, progress.last())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun movingIntoSameFolderIsAReportedNoOp() {
        val base = createTempDir(prefix = "kayx-storage-same-folder-")
        try {
            val source = File(base, "same.txt").apply { writeText("keep") }
            val result = StorageTransferRepository().transfer(
                context = null,
                sourceKeys = listOf(StorageLocation.Local(source).stableKey()),
                destinationKey = StorageLocation.Local(base).stableKey(),
                move = true,
                policy = Conflict.KEEP_BOTH,
                control = FileOps.TransferControl()
            ).getOrThrow()

            assertEquals(0, result.completed)
            assertEquals(1, result.skipped)
            assertTrue(source.exists())
            assertEquals(listOf("same.txt"), base.listFiles()?.map { it.name })
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun localCopyReportsCompletedBytesAndPreservesSource() {
        val base = createTempDir(prefix = "kayx-storage-copy-")
        try {
            val source = File(base, "source.bin").apply { writeBytes(ByteArray(180_000) { 11 }) }
            val destination = File(base, "destination").apply { mkdirs() }
            var copiedBytes = 0L
            val result = StorageTransferRepository().transfer(
                context = null,
                sourceKeys = listOf(StorageLocation.Local(source).stableKey()),
                destinationKey = StorageLocation.Local(destination).stableKey(),
                move = false,
                policy = Conflict.KEEP_BOTH,
                control = FileOps.TransferControl(),
                onProgress = { _, _, _, copied, _ -> copiedBytes = maxOf(copiedBytes, copied) }
            ).getOrThrow()

            assertEquals(1, result.completed)
            assertEquals(0, result.skipped)
            assertTrue(result.failed.isEmpty())
            assertEquals(source.length(), copiedBytes)
            assertEquals(source.readBytes().toList(), File(destination, source.name).readBytes().toList())
            assertFalse(result.cleanupWarnings.isNotEmpty())
            assertTrue(source.exists())
        } finally {
            base.deleteRecursively()
        }
    }
    @Test
    fun duplicateWithMappingReturnsTheExactCreatedDestination() {
        val base = createTempDir(prefix = "kayx-duplicate-mapping-")
        try {
            val source = File(base, "report.txt").apply { writeText("original payload") }
            val existing = File(base, "report (1).txt").apply { writeText("existing payload") }

            val mapping = FileOps.duplicateWithMapping(listOf(source)).getOrThrow().single()

            assertEquals(source, mapping.first)
            assertEquals("report (2).txt", mapping.second.name)
            assertEquals("original payload", mapping.second.readText())
            assertEquals("existing payload", existing.readText())
            assertTrue(source.exists())
        } finally {
            base.deleteRecursively()
        }
    }


    @Test
    fun reportsDurablePerItemOutcomeAndByteCheckpoint() {
        val base = createTempDir(prefix = "kayx-transfer-item-result-")
        try {
            val source = File(base, "source.bin").apply { writeBytes(ByteArray(4096) { 7 }) }
            val destination = File(base, "destination").apply { mkdirs() }
            val outcomes = mutableListOf<Triple<Int, StorageTransferRepository.ItemStatus, Long>>()
            val started = mutableListOf<Int>()
            val result = StorageTransferRepository().transfer(
                context = null,
                sourceKeys = listOf(StorageLocation.Local(source).stableKey()),
                destinationKey = StorageLocation.Local(destination).stableKey(),
                move = false,
                policy = Conflict.KEEP_BOTH,
                control = FileOps.TransferControl(),
                onItemStarted = { index -> started += index; true },
                onItemResult = { index, status, bytes ->
                    outcomes += Triple(index, status, bytes)
                    true
                }
            ).getOrThrow()

            assertEquals(1, result.completed)
            assertEquals(listOf(0), started)
            assertEquals(listOf(Triple(0, StorageTransferRepository.ItemStatus.COMPLETED, source.length())), outcomes)
            assertEquals(source.readBytes().toList(), File(destination, source.name).readBytes().toList())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun localSizeEstimateStopsAtEntryLimitAndKeepsDeterministicPartialTotal() {
        val root = createTempDir(prefix = "kayx-size-estimate-cap-")
        try {
            File(root, "a.bin").writeBytes(ByteArray(11))
            File(root, "b.bin").writeBytes(ByteArray(22))
            File(root, "c.bin").writeBytes(ByteArray(33))
            val estimate = boundedLocalSizeEstimate(root, maxEntries = 2, maxPending = 2)
            // The root consumes one entry; only one child is visited, regardless of filesystem order.
            assertEquals(0L, estimate)
            assertEquals(66L, boundedLocalSizeEstimate(root, maxEntries = 10, maxPending = 10))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun localSizeEstimateChecksCancellationDuringTraversal() {
        val root = createTempDir(prefix = "kayx-size-estimate-cancel-")
        try {
            File(root, "a.bin").writeBytes(ByteArray(11))
            File(root, "b.bin").writeBytes(ByteArray(22))
            var checks = 0
            val result = runCatching {
                boundedLocalSizeEstimate(root, maxEntries = 20, maxPending = 20) {
                    checks++
                    if (checks >= 3) throw IllegalStateException("cancelled")
                }
            }
            assertTrue(result.isFailure)
            assertEquals("cancelled", result.exceptionOrNull()?.message)
        } finally {
            root.deleteRecursively()
        }
    }

}
