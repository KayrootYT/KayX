package com.kayx.manager.data.storage

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class BoundedFileTreeWalkerTest {
    @Test fun walksFilesAcrossSubtreesWithoutFollowingSymlinks() {
        val root = Files.createTempDirectory("kayx-walk").toFile()
        try {
            val first = File(root, "first").apply { mkdirs() }
            val nested = File(first, "nested").apply { mkdirs() }
            val second = File(root, "second").apply { mkdirs() }
            val a = File(nested, "a.txt").apply { writeText("a") }
            val b = File(second, "b.txt").apply { writeText("b") }
            val outside = Files.createTempDirectory("kayx-outside").toFile()
            val external = File(outside, "external.txt").apply { writeText("outside") }
            val link = File(root, "linked")
            val symlinkCreated = runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess

            val progress = AtomicInteger()
            val result = walkFilesBounded(root, maxDepth = 8, parallelism = 2,
                onFileFound = { progress.incrementAndGet() }).toSet()
            assertEquals(result.size, progress.get())
            assertTrue(a in result)
            assertTrue(b in result)
            if (symlinkCreated) assertFalse(external in result)
            outside.deleteRecursively()
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun respectsDirectoryFilterAndDepthLimit() {
        val root = Files.createTempDirectory("kayx-depth").toFile()
        try {
            val included = File(root, "included").apply { mkdirs() }
            val excluded = File(root, "excluded").apply { mkdirs() }
            val deep = File(included, "one/two").apply { mkdirs() }
            val kept = File(included, "kept.txt").apply { writeText("ok") }
            val tooDeep = File(deep, "deep.txt").apply { writeText("no") }
            File(excluded, "hidden.txt").writeText("no")

            val result = walkFilesBounded(root, maxDepth = 1, parallelism = 1) {
                it.name != "excluded"
            }.toSet()
            assertTrue(kept in result)
            assertFalse(tooDeep in result)
            assertFalse(File(excluded, "hidden.txt") in result)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun zeroDepthIncludesOnlyFilesDirectlyInsideRoot() {
        val root = Files.createTempDirectory("kayx-zero-depth").toFile()
        try {
            val direct = File(root, "direct.txt").apply { writeText("root") }
            val nested = File(root, "folder/nested.txt").apply { parentFile?.mkdirs(); writeText("nested") }
            val result = walkFilesBounded(root, maxDepth = 0, parallelism = 3).toSet()
            assertTrue(direct in result)
            assertFalse(nested in result)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun handlesManyTopLevelDirectoriesWithFixedWorkerPool() {
        val root = Files.createTempDirectory("kayx-many-folders").toFile()
        try {
            val expected = (0 until 300).map { index ->
                File(root, "folder-$index").apply { mkdirs() }
                    .let { File(it, "item.txt").apply { writeText("x") } }
            }.toSet()
            val result = walkFilesBounded(root, maxDepth = 2, parallelism = 3).toSet()
            assertEquals(expected, result)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun propagatesWorkerCallbackFailure() {
        val root = Files.createTempDirectory("kayx-walk-failure").toFile()
        try {
            File(root, "folder").apply { mkdirs() }
                .let { File(it, "item.txt").writeText("x") }
            val failure = runCatching {
                walkFilesBounded(root, parallelism = 1, onFileFound = { error("callback failed") })
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
        } finally {
            root.deleteRecursively()
        }
    }
    @Test fun neverExceedsRequestedWorkerConcurrency() {
        val root = Files.createTempDirectory("kayx-walk-concurrency").toFile()
        try {
            repeat(24) { index ->
                File(root, "folder-$index").apply { mkdirs() }
                    .let { File(it, "item.txt").writeText("x") }
            }
            val active = java.util.concurrent.atomic.AtomicInteger()
            val maximum = java.util.concurrent.atomic.AtomicInteger()
            walkFilesBounded(root, maxDepth = 1, parallelism = 3, onFileFound = {
                val now = active.incrementAndGet()
                maximum.updateAndGet { previous -> maxOf(previous, now) }
                try { Thread.sleep(4) } finally { active.decrementAndGet() }
            })
            assertTrue("Worker concurrency must stay within the requested limit", maximum.get() <= 3)
            assertTrue("Wide roots should use more than one worker", maximum.get() > 1)
        } finally {
            root.deleteRecursively()
        }
    }
    @Test fun stopsAtTheConfiguredFileLimitAcrossConcurrentWorkers() {
        val root = Files.createTempDirectory("kayx-file-limit").toFile()
        try {
            repeat(120) { index ->
                File(root, "folder-$index").apply { mkdirs() }
                    .let { File(it, "item.txt").writeText("x") }
            }
            val progress = AtomicInteger()
            val result = walkFilesBounded(root, maxDepth = 2, parallelism = 4, maxFiles = 17,
                onFileFound = { progress.incrementAndGet() })
            assertEquals(17, result.size)
            assertEquals(17, progress.get())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun stopsTraversalAtTheConfiguredDirectoryEntryBudget() {
        val root = Files.createTempDirectory("kayx-entry-limit").toFile()
        try {
            repeat(40) { index -> File(root, "file-$index.txt").writeText("x") }
            val result = walkFilesBounded(root, maxDepth = 1, parallelism = 2,
                maxFiles = 40, maxEntries = 9)
            assertTrue("The walker must stop before retaining files beyond its entry budget", result.size <= 9)
        } finally {
            root.deleteRecursively()
        }
    }

}