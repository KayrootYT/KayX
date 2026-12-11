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
 * A fixed number of worker loops consume a shared directory queue. This is deliberately not
 * one Future per top-level directory: a storage root with thousands of folders must not create
 * thousands of queued tasks. Interrupting the caller cancels the workers and stops traversal.
 */
internal fun walkFilesBounded(
    root: File,
    maxDepth: Int = 20,
    parallelism: Int = 4,
    onFileFound: (File) -> Unit = {},
    includeDirectory: (File) -> Boolean = { true }
): List<File> {
    require(maxDepth >= 0) { "maxDepth must not be negative" }
    require(parallelism >= 1) { "parallelism must be positive" }
    if (!root.isDirectory || !root.canRead()) return emptyList()

    data class DirectoryTask(val directory: File, val depth: Int)

    val depthLimit = maxDepth.coerceAtLeast(1) // preserve the previous zero-depth behavior\n    val files = ConcurrentLinkedQueue<File>()
    val queue = ConcurrentLinkedQueue<DirectoryTask>()
    val pending = AtomicInteger(0)

    fun addDirectory(directory: File, depth: Int) {
        if (Files.isSymbolicLink(directory.toPath()) || !directory.isDirectory || !includeDirectory(directory)) return
        pending.incrementAndGet()
        queue.add(DirectoryTask(directory, depth))
    }

    val rootChildren = root.listFiles()?.toList().orEmpty()
    for (child in rootChildren) {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("File walk cancelled")
        if (Files.isSymbolicLink(child.toPath())) continue
        when {
            child.isFile -> {
                files.add(child)
                onFileFound(child)
            }
            child.isDirectory -> addDirectory(child, 0)
        }
    }
    if (pending.get() == 0) return files.toList()
    if (maxDepth == 0) return files.toList()

    val workerCount = parallelism.coerceAtMost(4).coerceAtMost(pending.get()).coerceAtLeast(1)
    val pool = Executors.newFixedThreadPool(workerCount)
    val workers = (0 until workerCount).map {
        pool.submit(Callable {
            while (!Thread.currentThread().isInterrupted && pending.get() > 0) {
                val task = queue.poll()
                if (task == null) {
                    Thread.yield()
                    continue
                }
                try {
                    if (!task.directory.canRead()) continue
                    val children = task.directory.listFiles() ?: continue
                    for (child in children) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException("File walk cancelled")
                        if (Files.isSymbolicLink(child.toPath())) continue
                        when {
                            child.isFile -> {
                                files.add(child)
                                onFileFound(child)
                            }
                            child.isDirectory -> {
                                // Match walkFileTree's maxDepth: depth 1 visits the starting
                                // directory and its files, but does not descend into child dirs.
                                if (task.depth + 1 < depthLimit) addDirectory(child, task.depth + 1)
                                else if (includeDirectory(child)) Unit
                            }
                        }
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
