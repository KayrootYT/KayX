package com.kayx.manager.data.archive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveRepositoryTest {
    private fun tempDir(): File = kotlin.io.path.createTempDirectory("kayx-archive-test").toFile()

    private fun zip(file: File, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(file.outputStream().buffered()).use { output ->
            entries.forEach { (name, bytes) ->
                output.putNextEntry(ZipEntry(name))
                output.write(bytes)
                output.closeEntry()
            }
        }
    }

    @Test fun extractionCreatesOnlyFilesInsideDestination() {
        val root = tempDir()
        try {
            val archive = File(root, "safe.zip")
            zip(archive, listOf("docs/readme.txt" to "hello".toByteArray()))
            val (destination, count) = ArchiveRepository().extract(archive, names = null).getOrThrow()
            assertEquals(1, count)
            assertEquals("hello", File(destination, "docs/readme.txt").readText())
            assertTrue(destination.canonicalPath.startsWith(root.canonicalPath))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun extractionRejectsTraversalAndCleansPartialOutput() {
        val root = tempDir()
        try {
            val archive = File(root, "traversal.zip")
            zip(archive, listOf("safe.txt" to byteArrayOf(1), "../escape.txt" to byteArrayOf(2)))
            val result = ArchiveRepository().extract(archive, names = null)
            assertTrue(result.isFailure)
            assertFalse(File(root, "escape.txt").exists())
            assertFalse(File(root, "traversal").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun extractionEnforcesActualExpandedByteLimit() {
        val root = tempDir()
        try {
            val archive = File(root, "large.zip")
            zip(archive, listOf("payload.bin" to ByteArray(1024) { 7 }))
            val result = ArchiveRepository().extract(
                archive,
                names = null,
                limits = ArchiveRepository.ArchiveLimits(maxEntries = 10, maxExtractedBytes = 128)
            )
            assertTrue(result.isFailure)
            assertFalse(File(root, "large").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun archiveListingRejectsUnsafeEntryNames() {
        val root = tempDir()
        try {
            val archive = File(root, "unsafe-list.zip")
            zip(archive, listOf("../outside.txt" to byteArrayOf(1)))
            try {
                ArchiveRepository().list(archive)
                fail("Unsafe archive path should be rejected")
            } catch (expected: IllegalArgumentException) {
                assertNotNull(expected.message)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun multiExtractRecognizesSupportedArchiveFamilies() {
        assertTrue(MultiExtract.canExtract("backup.rar"))
        assertTrue(MultiExtract.canExtract("backup.7z"))
        assertTrue(MultiExtract.canExtract("backup.tar.xz"))
        assertTrue(MultiExtract.canExtract("package.apks"))
        assertFalse(MultiExtract.canExtract("notes.txt"))
    }
}
