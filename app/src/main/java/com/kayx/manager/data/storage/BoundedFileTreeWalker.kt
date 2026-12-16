package com.kayx.manager.data.storage

import java.io.File
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Walks a directory without following symbolic links.
 *
 * The root itself is the first queue item, so a very wide storage root is processed by the same
 * bounded worker pool as every other directory. No duplicate top-level File list or Future per
 * folder is allocated. Interrupting the caller cancels the workers and stops traversal.
 */
internal fun walkFilesBounded(
    root: File,
    maxDepth: Int = 20,
    parallelism: Int = 4,
    maxFiles: Int = 50_000,
    maxDirectories: Int = 100_000,
    maxEntries: Int = 250_000,
    onFileFound: (File) -> Unit = {},
    onLimitReached: () -> Unit = {},
    includeDirectory: (File) -> Boolean = { true }
): List<File> {
    require(maxDepth >= 0) { "maxDepth must not be negative" }
    require(parallelism >= 1) { "parallelism must be positive" }
    require(maxFiles >= 1) { "maxFiles must be positive" }
    require(maxDirectories >= 1) { "maxDirectories must be positive" }
    require(maxEntries >= 1) { "maxEntries must be positive" }
    if (!root.isDirectory || !root.canRead()) return emptyList()

    data class DirectoryTask(val directory: File, val depth: Int)

    val depthLimit = maxDepth.coerceAtLeast(1)
    val files = ConcurrentLinkedQueue<File>()
    val queue = ConcurrentLinkedQueue<DirectoryTask>()
    val pending = AtomicInteger(1)
    val fileCount = AtomicInteger(0)
    val directoryCount = AtomicInteger(1)
    val entryCount = AtomicInteger(0)
    val limitReached = java.util.concurrent.atomic.AtomicBoolean(false)
    // Depth -1 makes the root's immediate child directories depth 0, preserving the
    // established maxDepth behavior (including maxDepth == 0: root files only).
    queue.add(DirectoryTask(root, -1))

    fun addDirectory(directory: File, depth: Int) {
        if (Files.isSymbolicLink(directory.toPath()) || !directory.isDirectory || !includeDirectory(directory)) return
        var reserved = false
        while (!reserved) {
            val current = directoryCount.get()
            if (current >= maxDirectories) { limitReached.set(true); onLimitReached(); return }
            reserved = directoryCount.compareAndSet(current, current + 1)
        }
        pending.incrementAndGet()
        queue.add(DirectoryTask(directory, depth))
    }

    val workerCount = parallelism.coerceAtMost(4).coerceAtLeast(1)
    val pool = Executors.newFixedThreadPool(workerCount)
    val workers = (0 until workerCount).map {
        pool.submit(Callable {
            while (!Thread.currentThread().isInterrupted && !limitReached.get() && pending.get() > 0) {
                val task = queue.poll()
                if (task == null) {
                    Thread.yield()
                    continue
                }
                try {
                    if (!task.directory.canRead()) continue
                    // DirectoryStream iterates incrementally; File.listFiles() would allocate
                    // one File object for every child in a huge single directory.
                    val children = runCatching { Files.newDirectoryStream(task.directory.toPath()) }.getOrNull() ?: continue
                    try {
                        for (childPath in children) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException("File walk cancelled")
                            if (limitReached.get()) break
                            if (entryCount.incrementAndGet() > maxEntries) {
                                limitReached.set(true)
                                onLimitReached()
                                break
                            }
                            if (Files.isSymbolicLink(childPath)) continue
                            val child = childPath.toFile()
                            when {
                                child.isFile -> {
                                    // Reserve atomically so concurrent workers can never exceed maxFiles.
                                    var reserved = false
                                    while (!reserved) {
                                        val current = fileCount.get()
                                        if (current >= maxFiles) {
                                            limitReached.set(true)
                                            onLimitReached()
                                            break
                                        }
                                        reserved = fileCount.compareAndSet(current, current + 1)
                                    }
                                    if (!reserved) break
                                    files.add(child)
                                    onFileFound(child)
                                }
                                child.isDirectory -> {
                                    // A zero depth still includes files directly inside root, but
                                    // does not descend into any child directory.
                                    if (maxDepth > 0 && task.depth + 1 < depthLimit) {
                                        addDirectory(child, task.depth + 1)
                                    }
                                }
                            }
                        }
                    } finally {
                        children.close()
                    }
                } finally {
                    pending.decrementAndGet()
                }
            }
        })
    }

    try {
        workers.forEach { it.get() }
    } catch (failure: InterruptedException) {
        workers.forEach { it.cancel(true) }
        Thread.currentThread().interrupt()
        throw failure
    } catch (failure: java.util.concurrent.ExecutionException) {
        workers.forEach { it.cancel(true) }
        throw (failure.cause ?: failure)
    } finally {
        pool.shutdownNow()
        if (!pool.awaitTermination(2, TimeUnit.SECONDS)) {
            // Workers check interruption between every directory entry.
        }
    }
    return files.toList()
}
