package com.kayx.manager.data.filesystem

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class FileTransferControlTest {
    @Test
    fun cancellableFolderMetricsCountRegularFilesAndDoNotFollowSymlinks() = runBlocking {
        val base = createTempDir(prefix = "kayx-folder-metrics-")
        try {
            val root = File(base, "root").apply { mkdirs() }
            val nested = File(root, "nested").apply { mkdirs() }
            File(root, "one.bin").writeBytes(ByteArray(17))
            File(nested, "two.bin").writeBytes(ByteArray(23))
            val outside = File(base, "outside.bin").apply { writeBytes(ByteArray(99)) }
            val link = File(root, "external")
            val linked = runCatching { java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess

            val (bytes, count) = FileOps.sizeAndCountCancellable(root)
            assertEquals(40L, bytes)
            assertEquals(2, count)
            if (linked) assertTrue(link.exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun interruptibleTreeCopyPreservesNestedFilesAndTimestamps() {
        val base = createTempDir(prefix = "kayx-tree-copy-")
        try {
            val source = File(base, "source").apply { mkdirs() }
            val nested = File(source, "nested").apply { mkdirs() }
            val file = File(nested, "data.txt").apply { writeText("copy-me") }
            val stamp = file.lastModified()
            val destination = File(base, "destination")

            FileOps.copyTreeInterruptible(source, destination)

            assertEquals("copy-me", File(destination, "nested/data.txt").readText())
            assertEquals(stamp, File(destination, "nested/data.txt").lastModified())
            assertTrue(FileOps.deleteTreeInterruptible(destination))
            assertFalse(destination.exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun interruptibleDeleteRemovesTreeWithoutFollowingSymlinks() {
        val base = createTempDir(prefix = "kayx-interruptible-delete-")
        try {
            val root = File(base, "root").apply { mkdirs() }
            File(root, "nested").mkdirs()
            File(root, "nested/data.txt").writeText("delete")
            val outside = File(base, "outside.txt").apply { writeText("preserve") }
            val link = File(root, "external")
            val linked = runCatching { java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess

            assertTrue(FileOps.deleteTreeInterruptible(root))

            assertFalse(root.exists())
            assertTrue(outside.exists())
            assertEquals("preserve", outside.readText())
            if (linked) assertFalse(java.nio.file.Files.exists(link.toPath()))
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun cancellableDeleteRemovesTreeWithoutFollowingSymlinks() = runBlocking {
        val base = createTempDir(prefix = "kayx-delete-tree-")
        try {
            val root = File(base, "root").apply { mkdirs() }
            File(root, "nested").mkdirs()
            File(root, "nested/data.txt").writeText("delete")
            val outside = File(base, "outside.txt").apply { writeText("preserve") }
            runCatching { java.nio.file.Files.createSymbolicLink(File(root, "external").toPath(), outside.toPath()) }

            FileOps.deleteTreeCancellable(root)

            assertFalse(root.exists())
            assertTrue(outside.exists())
            assertEquals("preserve", outside.readText())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun cancelledTransferDoesNotLeaveDestinationPayload() {
        val base = createTempDir(prefix = "kayx-transfer-cancel-")
        try {
            val source = File(base, "source.bin").apply { writeBytes(ByteArray(4096) { 7 }) }
            val destination = File(base, "destination").apply { mkdirs() }
            val control = FileOps.TransferControl()

            val result = FileOps.transfer(
                listOf(source),
                destination,
                move = false,
                policy = Conflict.KEEP_BOTH,
                onProgress = { _, _, _ -> control.cancel() },
                control = control
            )

            assertTrue(result.isFailure)
            assertTrue(control.isStopped())
            assertFalse(File(destination, source.name).exists())
            assertTrue(source.exists())

            val moveSource = File(base, "move-source.bin").apply { writeBytes(ByteArray(1024) { 4 }) }
            val moveControl = FileOps.TransferControl()
            val moveResult = FileOps.transfer(
                listOf(moveSource), destination, move = true, policy = Conflict.KEEP_BOTH,
                onProgress = { _, _, _ -> moveControl.cancel() }, control = moveControl
            )
            assertTrue(moveResult.isFailure)
            assertTrue("Cancellation from progress must prevent fast rename moves", moveSource.exists())
            assertFalse(File(destination, moveSource.name).exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun cancellationDuringSingleFileCopyRemovesPartialDestination() {
        val base = createTempDir(prefix = "kayx-transfer-mid-cancel-")
        try {
            val source = File(base, "source.bin").apply { writeBytes(ByteArray(32 * 1024) { 9 }) }
            val destination = File(base, "destination").apply { mkdirs() }
            val control = FileOps.TransferControl()

            val result = FileOps.transfer(
                listOf(source),
                destination,
                move = false,
                policy = Conflict.KEEP_BOTH,
                control = control,
                onBytesCopied = { control.cancel() }
            )

            assertTrue(result.isFailure)
            assertFalse(File(destination, source.name).exists())
            assertTrue(source.exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun reportsActualBytesWrittenDuringCopy() {
        val base = createTempDir(prefix = "kayx-transfer-progress-")
        try {
            val source = File(base, "source.bin").apply { writeBytes(ByteArray(150_000) { 3 }) }
            val destination = File(base, "destination").apply { mkdirs() }
            var copiedBytes = 0L

            val result = FileOps.transfer(
                listOf(source), destination, move = false, policy = Conflict.KEEP_BOTH,
                onBytesCopied = { copiedBytes += it }
            )

            assertTrue(result.isSuccess)
            assertEquals(source.length(), copiedBytes)
            assertEquals(source.length(), File(destination, source.name).length())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun copyTransferPreservesNestedDirectoryContents() {
        val base = createTempDir(prefix = "kayx-transfer-copy-")
        try {
            val source = File(base, "source").apply { mkdirs() }
            File(source, "nested").mkdirs()
            File(source, "nested/data.txt").writeText("KayX transfer test")
            val destination = File(base, "destination").apply { mkdirs() }

            val result = FileOps.transfer(
                listOf(source),
                destination,
                move = false,
                policy = Conflict.KEEP_BOTH
            )

            assertTrue(result.isSuccess)
            assertTrue(File(destination, "source/nested/data.txt").readText() == "KayX transfer test")
            assertTrue(source.exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun copyRefusesToFollowSymbolicLinkSources() {
        val base = createTempDir(prefix = "kayx-transfer-symlink-")
        try {
            val outside = File(base, "outside.txt").apply { writeText("keep") }
            val link = File(base, "linked.txt")
            try {
                java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath())
            } catch (_: UnsupportedOperationException) {
                return
            } catch (_: SecurityException) {
                return
            }
            val destination = File(base, "destination").apply { mkdirs() }
            val result = FileOps.transfer(listOf(link), destination, move = false, policy = Conflict.KEEP_BOTH)
            assertTrue(result.isFailure)
            assertFalse(File(destination, link.name).exists())
            assertTrue(outside.readText() == "keep")
            assertTrue(link.exists())
        } finally {
            base.deleteRecursively()
        }
    }
    @Test
    fun failedOrCompletedControlCannotStartAnotherTransfer() {
        val base = createTempDir(prefix = "kayx-terminal-transfer-")
        try {
            val source = File(base, "source.txt").apply { writeText("keep") }
            val destination = File(base, "destination").apply { mkdirs() }
            val failed = FileOps.TransferControl().apply { fail() }
            val failedResult = FileOps.transfer(listOf(source), destination, false, Conflict.KEEP_BOTH, control = failed)
            assertTrue(failedResult.isFailure)
            assertFalse(File(destination, source.name).exists())
            assertTrue(source.exists())
            val failedMove = FileOps.transfer(listOf(source), destination, true, Conflict.KEEP_BOTH, control = failed)
            assertTrue(failedMove.isFailure)
            assertTrue("A failed control must not rename the source", source.exists())

            val completed = FileOps.TransferControl().apply { complete() }
            val completedResult = FileOps.transfer(listOf(source), destination, false, Conflict.KEEP_BOTH, control = completed)
            assertTrue(completedResult.isFailure)
            assertFalse(File(destination, source.name).exists())
            assertTrue(source.exists())
            val completedMove = FileOps.transfer(listOf(source), destination, true, Conflict.KEEP_BOTH, control = completed)
            assertTrue(completedMove.isFailure)
            assertTrue("A completed control must not rename the source", source.exists())
        } finally {
            base.deleteRecursively()
        }
    }

    @Test
    fun pausedTransferWaitsUntilResumed() {
        val control = FileOps.TransferControl().apply { pause() }
        val entered = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val worker = Thread {
            entered.countDown()
            control.awaitActive()
            finished.countDown()
        }
        worker.start()
        try {
            assertTrue(entered.await(1, TimeUnit.SECONDS))
            assertFalse(finished.await(150, TimeUnit.MILLISECONDS))
            control.resume()
            assertTrue(finished.await(2, TimeUnit.SECONDS))
        } finally {
            worker.join(2_000)
        }
    }

    @Test
    fun cancellingWhilePausedUnblocksTransferGate() {
        val control = FileOps.TransferControl().apply { pause() }
        val entered = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val failed = java.util.concurrent.atomic.AtomicBoolean(false)
        val worker = Thread {
            entered.countDown()
            try { control.awaitActive() } catch (_: IllegalStateException) { failed.set(true) }
            finally { finished.countDown() }
        }
        worker.start()
        try {
            assertTrue(entered.await(1, TimeUnit.SECONDS))
            control.cancel()
            assertTrue(finished.await(2, TimeUnit.SECONDS))
            assertTrue(failed.get())
        } finally {
            worker.join(2_000)
        }
    }

    @Test
    fun durablePauseCommandPausesAndDurableResumeCommandReleasesGate() {
        val command = java.util.concurrent.atomic.AtomicReference("PAUSE")
        val control = FileOps.TransferControl(externalCommand = { command.get() })
        val finished = CountDownLatch(1)
        val worker = Thread {
            control.awaitActive()
            finished.countDown()
        }
        worker.start()
        try {
            Thread.sleep(150)
            assertEquals(FileOps.TransferState.PAUSED, control.state)
            assertFalse(finished.await(100, TimeUnit.MILLISECONDS))
            command.set("RUN")
            assertTrue(finished.await(2, TimeUnit.SECONDS))
            assertEquals(FileOps.TransferState.RUNNING, control.state)
        } finally {
            worker.join(2_000)
        }
    }

    @Test
    fun durableCancelCommandUnblocksPausedTransferGate() {
        val command = java.util.concurrent.atomic.AtomicReference("PAUSE")
        val control = FileOps.TransferControl(externalCommand = { command.get() })
        val failed = java.util.concurrent.atomic.AtomicBoolean(false)
        val finished = CountDownLatch(1)
        val worker = Thread {
            try { control.awaitActive() } catch (_: IllegalStateException) { failed.set(true) }
            finally { finished.countDown() }
        }
        worker.start()
        try {
            Thread.sleep(150)
            assertEquals(FileOps.TransferState.PAUSED, control.state)
            command.set("CANCEL")
            assertTrue(finished.await(2, TimeUnit.SECONDS))
            assertTrue(failed.get())
            assertEquals(FileOps.TransferState.CANCELLED, control.state)
        } finally {
            worker.join(2_000)
        }
    }


}
