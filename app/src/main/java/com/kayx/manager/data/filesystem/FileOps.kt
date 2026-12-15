package com.kayx.manager.data.filesystem

import android.system.Os
import com.kayx.manager.domain.model.FileItem
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

enum class Conflict { REPLACE, KEEP_BOTH, SKIP }

/** MT-Manager-style file helpers: permissions, symlinks, conflicts, batch rename, content search. */
object FileOps {
    enum class TransferState { RUNNING, PAUSED, CANCELLED, FAILED, COMPLETE }

    data class TransferControl(
        @Volatile var state: TransferState = TransferState.RUNNING,
        @Volatile var retryCount: Int = 0,
        private val externalCommand: (() -> String?)? = null
    ) {
        private fun refreshExternalCommand() {
            val command = runCatching { externalCommand?.invoke() }.getOrNull() ?: return
            when (command) {
                "RUN" -> resume()
                "PAUSE" -> pause()
                "CANCEL" -> cancel()
            }
        }
        fun pause() { if (state == TransferState.RUNNING) state = TransferState.PAUSED }
        fun resume() { if (state == TransferState.PAUSED) state = TransferState.RUNNING }
        fun cancel() {
            if (state == TransferState.RUNNING || state == TransferState.PAUSED) {
                state = TransferState.CANCELLED
            }
        }
        fun fail() {
            if (state == TransferState.RUNNING || state == TransferState.PAUSED) {
                state = TransferState.FAILED
            }
        }
        fun complete() {
            if (state == TransferState.RUNNING) state = TransferState.COMPLETE
        }
        fun isStopped(): Boolean = state == TransferState.CANCELLED

        /**
         * Shared gate used by local and SAF stream copies. Terminal states must never
         * fall through as if the transfer were active; pause remains responsive to cancel.
         */
        fun awaitActive() {
            refreshExternalCommand()
            while (state == TransferState.PAUSED) {
                Thread.sleep(50)
                refreshExternalCommand()
            }
            check(state == TransferState.RUNNING) {
                when (state) {
                    TransferState.CANCELLED -> "Transfer cancelled"
                    TransferState.FAILED -> "Transfer is in a failed state"
                    TransferState.COMPLETE -> "Transfer is already complete"
                    TransferState.PAUSED -> "Transfer paused"
                    TransferState.RUNNING -> "Transfer is not active"
                }
            }
        }
    }

    data class TransferProgress(
        val completedItems: Int,
        val totalItems: Int,
        val completedBytes: Long,
        val totalBytes: Long,
        val currentName: String,
        val state: TransferState
    )

    fun sizeAndCount(f: File): Pair<Long, Int> {
        if (f.isFile) return f.length() to 1
        var size = 0L; var n = 0
        f.walkTopDown().forEach { if (it != f) { n++; if (it.isFile) size += it.length() } }
        return size to n
    }

    private fun checkThreadNotInterrupted() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException("File operation cancelled")
    }

    /** Interruptible, symlink-safe copy used by synchronous recovery operations on IO threads. */
    fun copyTreeInterruptible(source: File, destination: File) {
        require(source.exists() && !Files.isSymbolicLink(source.toPath())) { "Invalid copy source" }
        val pending = ArrayDeque<Pair<File, File>>()
        pending.addLast(source to destination)
        while (pending.isNotEmpty()) {
            checkThreadNotInterrupted()
            val (src, dst) = pending.removeLast()
            require(!Files.isSymbolicLink(src.toPath())) { "Symbolic links are not copied" }
            if (src.isDirectory) {
                check(dst.mkdirs() || dst.isDirectory) { "Cannot create folder ${dst.name}" }
                val children = src.listFiles() ?: error("Cannot read folder ${src.name}")
                children.sortedByDescending { it.name }.forEach { child ->
                    pending.addLast(child to File(dst, child.name))
                }
            } else if (src.isFile) {
                dst.parentFile?.let { check(it.mkdirs() || it.isDirectory) }
                src.inputStream().buffered().use { input ->
                    java.io.FileOutputStream(dst).buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkThreadNotInterrupted()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                        output.flush()
                    }
                }
                dst.setLastModified(src.lastModified())
            } else {
                error("Unsupported file type: ${src.name}")
            }
        }
    }

    /** Interruptible post-order deletion for synchronous IO workers. */
    fun deleteTreeInterruptible(root: File): Boolean {
        if (!root.exists() && !Files.isSymbolicLink(root.toPath())) return true
        val pending = ArrayDeque<Pair<File, Boolean>>()
        pending.addLast(root to false)
        while (pending.isNotEmpty()) {
            checkThreadNotInterrupted()
            val (item, visited) = pending.removeLast()
            if (Files.isSymbolicLink(item.toPath()) || !item.isDirectory) {
                if ((item.exists() || Files.isSymbolicLink(item.toPath())) && !item.delete()) return false
            } else if (visited) {
                if (!item.delete()) return false
            } else {
                pending.addLast(item to true)
                val children = item.listFiles() ?: return false
                children.forEach { pending.addLast(it to false) }
            }
        }
        return true
    }

    /** Cancellable post-order deletion. Symbolic links are unlinked, never traversed. */
    suspend fun deleteTreeCancellable(root: File) = withContext(Dispatchers.IO) {
        if (!root.exists() && !Files.isSymbolicLink(root.toPath())) return@withContext
        val pending = ArrayDeque<Pair<File, Boolean>>()
        pending.addLast(root to false)
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (item, visited) = pending.removeLast()
            if (Files.isSymbolicLink(item.toPath()) || !item.isDirectory) {
                if (item.exists() || Files.isSymbolicLink(item.toPath())) {
                    check(item.delete()) { "Could not delete ${item.name}" }
                }
            } else if (visited) {
                check(item.delete()) { "Could not delete folder ${item.name}" }
            } else {
                pending.addLast(item to true)
                val children = item.listFiles() ?: error("Cannot read folder ${item.name}")
                children.forEach { pending.addLast(it to false) }
            }
        }
    }

    /** Cancellable, symlink-safe folder metrics for properties screens and large selections. */
    suspend fun sizeAndCountCancellable(root: File): Pair<Long, Int> = withContext(Dispatchers.IO) {
        if (Files.isSymbolicLink(root.toPath())) return@withContext 0L to 0
        if (root.isFile) return@withContext root.length() to 1
        if (!root.isDirectory) return@withContext 0L to 0

        var totalBytes = 0L
        var entries = 0
        val pending = ArrayDeque<File>()
        pending.addLast(root)
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val directory = pending.removeLast()
            val children = directory.listFiles() ?: continue
            for ((index, child) in children.withIndex()) {
                if (index % 64 == 0) currentCoroutineContext().ensureActive()
                if (Files.isSymbolicLink(child.toPath())) continue
                when {
                    child.isFile -> {
                        totalBytes += child.length()
                        entries++
                    }
                    child.isDirectory -> pending.addLast(child)
                }
            }
        }
        totalBytes to entries
    }

    fun modeOf(f: File): Int? = runCatching { Os.stat(f.absolutePath).st_mode and 0xFFF }.getOrNull()

    fun modeString(mode: Int): String {
        val sb = StringBuilder()
        val chars = "rwxrwxrwx"
        for (i in 0 until 9) sb.append(if (mode and (1 shl (8 - i)) != 0) chars[i] else '-')
        return sb.toString()
    }

    fun chmod(f: File, mode: Int, recursive: Boolean) {
        if (recursive && f.isDirectory) f.walkTopDown().forEach { Os.chmod(it.absolutePath, mode) }
        else Os.chmod(f.absolutePath, mode)
    }

    fun symlink(target: File, link: File) {
        check(!link.exists()) { "${link.name} already exists" }
        Os.symlink(target.absolutePath, link.absolutePath)
    }

    private val compoundExts = listOf(".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tar.lz")

    fun uniqueName(dir: File, name: String, reservedPaths: Set<String> = emptySet()): File {
        var t = File(dir, name)
        if (!t.exists() && t.absolutePath !in reservedPaths) return t
        val compound = compoundExts.firstOrNull { name.lowercase().endsWith(it) && name.length > it.length }
        val dot = if (compound != null) name.length - compound.length else name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (t.exists() || t.absolutePath in reservedPaths) { t = File(dir, "$base ($i)$ext"); i++ }
        return t
    }

    fun conflicts(files: List<File>, dst: File): List<String> = files.filter {
        val d = File(dst, it.name)
        d.exists() && d.canonicalPath != it.canonicalPath
    }.map { it.name }

    private fun copyAny(src: File, dest: File) = copyAny(src, dest, TransferControl())

    private fun awaitTransfer(control: TransferControl) = control.awaitActive()

    /** Stream files in bounded chunks so pause/cancel also works during a single large file. */
    private fun copyFileControlled(src: File, dest: File, control: TransferControl, onBytesCopied: (Long) -> Unit = {}) {
        dest.parentFile?.let { check(it.exists() || it.mkdirs()) { "Cannot create destination folder: ${it.path}" } }
        java.io.FileInputStream(src).use { input ->
            java.io.FileOutputStream(dest, false).use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    awaitTransfer(control)
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    onBytesCopied(count.toLong())
                }
                // Treat cancellation after the final read but before the file commit as a cancel.
                awaitTransfer(control)
                output.fd.sync()
            }
        }
    }

    private fun copyAny(src: File, dest: File, control: TransferControl, onBytesCopied: (Long) -> Unit = {}) {
        awaitTransfer(control)
        val lexicalPath = src.absolutePath
        check(src.canonicalPath == lexicalPath) { "Refusing to follow symbolic link: ${src.name}" }
        if (src.isDirectory) {
            check(dest.mkdir()) { "Cannot create folder: ${dest.name}" }
            val children = src.listFiles() ?: error("Cannot read folder: ${src.name}")
            for (child in children) {
                awaitTransfer(control)
                copyAny(child, File(dest, child.name), control, onBytesCopied)
            }
            awaitTransfer(control)
        } else copyFileControlled(src, dest, control, onBytesCopied)
    }

    /** Cancellable post-order source cleanup after a verified move copy. */
    private fun deleteTreeControlled(root: File, control: TransferControl): Boolean {
        val pending = ArrayDeque<Pair<File, Boolean>>()
        pending.addLast(root to false)
        while (pending.isNotEmpty()) {
            awaitTransfer(control)
            val (item, visited) = pending.removeLast()
            if (java.nio.file.Files.isSymbolicLink(item.toPath()) || !item.isDirectory) {
                if ((item.exists() || java.nio.file.Files.isSymbolicLink(item.toPath())) && !item.delete()) return false
            } else if (visited) {
                if (!item.delete()) return false
            } else {
                pending.addLast(item to true)
                val children = item.listFiles() ?: return false
                children.forEach { pending.addLast(it to false) }
            }
        }
        return true
    }

    /** Like [copyAny], but removes a half-written destination when the copy fails. */
    private fun copyClean(src: File, dest: File) {
        try { copyAny(src, dest) } catch (e: Exception) { dest.deleteRecursively(); throw e }
    }

    private fun copyClean(src: File, dest: File, control: TransferControl, onBytesCopied: (Long) -> Unit = {}) {
        try { copyAny(src, dest, control, onBytesCopied) } catch (e: Exception) { deleteTreeInterruptible(dest); throw e }
    }

    /** Copy or move [files] into [dst] using [policy] for name conflicts. Returns number of items processed. */
    fun transfer(
        files: List<File>, dst: File, move: Boolean, policy: Conflict,
        onProgress: (completed: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> },
        control: TransferControl = TransferControl(),
        onBytesCopied: (Long) -> Unit = {}
    ): Result<Int> = runCatching {
        var n = 0
        val total = files.size
        for ((index, f) in files.withIndex()) {
            // Apply the same terminal-state and pause gate before every item, including
            // fast rename-only moves that otherwise bypass the chunk-copy checks.
            awaitTransfer(control)
            onProgress(index, total, f.name)
            // Progress callbacks may synchronously pause/cancel the operation.
            // Recheck before conflict staging or a fast rename-based move mutates files.
            awaitTransfer(control)
            check(f.exists()) { "Source not found: ${f.name}" }
            var dest = File(dst, f.name)
            var replaceBackup: File? = null
            if (f.isDirectory) {
                // must run before any conflict handling: "replace" deletes the destination first
                val src = f.canonicalPath.trimEnd(File.separatorChar) + File.separator
                check(!(dst.canonicalPath.trimEnd(File.separatorChar) + File.separator).startsWith(src)) { "Cannot copy a folder into itself" }
            }
            val same = dest.exists() && dest.canonicalPath == f.canonicalPath
            if (same && move) { onProgress(index + 1, total, f.name); continue }
            if (dest.exists()) {
                when {
                    same -> dest = uniqueName(dst, f.name)
                    policy == Conflict.SKIP -> { onProgress(index + 1, total, f.name); continue }
                    policy == Conflict.KEEP_BOTH -> dest = uniqueName(dst, f.name)
                    else -> {
                        val backup = File(dst, ".kayx-replace-${System.nanoTime()}-${dest.name}")
                        check(!backup.exists()) { "Could not create replacement backup" }
                        check(dest.renameTo(backup)) { "Could not stage existing ${f.name}" }
                        replaceBackup = backup
                    }
                }
            }
            var preserveCompletedCopy = false
            try {
                if (move) {
                    if (!f.renameTo(dest)) {
                        copyClean(f, dest, control, onBytesCopied)
                        // Cancellation before the commit point must leave the original untouched.
                        awaitTransfer(control)
                        // Once the full destination copy exists and the move is committed, never
                        // delete it merely because source cleanup fails after partial progress.
                        preserveCompletedCopy = true
                        if (!deleteTreeControlled(f, control)) {
                            replaceBackup?.let { backup ->
                                if (backup.exists()) {
                                    val preservedOld = uniqueName(dst, f.name)
                                    check(backup.renameTo(preservedOld)) { "Copied destination, but could not preserve the replaced item" }
                                }
                            }
                            // The destination is complete even though the move could not remove
                            // every source byte. Mark this item processed so retry never duplicates it.
                            onProgress(index + 1, total, f.name)
                            error("Copied ${f.name}, but source cleanup failed; destination copy was retained")
                        }
                    }
                } else copyClean(f, dest, control, onBytesCopied)
                replaceBackup?.deleteRecursively()
            } catch (e: Exception) {
                if (!preserveCompletedCopy) dest.deleteRecursively()
                replaceBackup?.let { backup ->
                    if (backup.exists()) {
                        val restoreTarget = if (preserveCompletedCopy) uniqueName(dst, f.name) else dest
                        check(backup.renameTo(restoreTarget)) { "Transfer failed and existing file could not be restored" }
                    }
                }
                throw e
            }
            n++
            onProgress(index + 1, total, f.name)
        }
        n
    }

    fun duplicate(files: List<File>): Result<Unit> = duplicateWithMapping(files).map { Unit }

    /** Duplicate files and return each exact source -> created destination mapping. */
    fun duplicateWithMapping(files: List<File>): Result<List<Pair<File, File>>> = runCatching {
        files.map { source ->
            require(source.exists() && !java.nio.file.Files.isSymbolicLink(source.toPath())) {
                "Invalid duplicate source: ${source.name}"
            }
            val destination = uniqueName(source.parentFile ?: source, source.name)
            copyClean(source, destination, TransferControl())
            source to destination
        }
    }

    fun globToRegex(glob: String): Regex {
        val sb = StringBuilder()
        for (c in glob) when (c) {
            '*' -> sb.append(".*"); '?' -> sb.append('.')
            '.', '(', ')', '+', '|', '^', '$', '@', '%', '{', '}', '[', ']', '\\' -> sb.append('\\').append(c)
            else -> sb.append(c)
        }
        return Regex(sb.toString(), RegexOption.IGNORE_CASE)
    }

    /**
     * Rename [files] in one go. If [find] is blank, [replace] is a template: {n} counter, {name} base name, {ext} extension with dot.
     * Otherwise [find] is replaced by [replace] (literal or regex); {n}/{name}/{ext} also work in [replace].
     */
    fun batchRename(files: List<File>, find: String, replace: String, regex: Boolean, start: Int): Result<Unit> =
        batchRenameWithMapping(files, find, replace, regex, start).map { Unit }

    /** Performs the same atomic two-phase rename and returns the exact original -> final paths. */
    fun batchRenameWithMapping(files: List<File>, find: String, replace: String, regex: Boolean, start: Int): Result<List<Pair<File, File>>> = runCatching {
        require(replace.isNotEmpty() || find.isNotEmpty()) { "Nothing to do" }
        val rx = if (find.isNotEmpty() && regex) Regex(find) else null
        val plan = files.mapIndexed { i, f ->
            val base = f.nameWithoutExtension
            val ext = if (f.extension.isEmpty()) "" else "." + f.extension
            fun tpl(s: String, quote: Boolean = false): String {
                fun q(v: String) = if (quote) java.util.regex.Matcher.quoteReplacement(v) else v
                return s.replace("{n}", (start + i).toString()).replace("{name}", q(base)).replace("{ext}", q(ext))
            }
            val newName = when {
                find.isBlank() -> tpl(replace)
                rx != null -> rx.replace(f.name, tpl(replace, true))
                else -> f.name.replace(find, tpl(replace))
            }
            f to newName
        }
        require(plan.all { it.second.isNotBlank() && !it.second.contains('/') && it.second != "." && it.second != ".." }) { "Invalid resulting name" }
        require(plan.map { it.second }.toSet().size == plan.size) { "Resulting names are not unique" }
        val sources = files.map { it.absolutePath }.toSet()
        for ((f, nn) in plan) {
            val d = File(f.parentFile, nn)
            check(!d.exists() || d.absolutePath in sources) { "$nn already exists" }
        }
        // two-phase to survive swaps
        val done = ArrayList<Triple<File, File, File>>() // temp, final, original
        val finished = HashSet<File>()
        try {
            for ((idx, pair) in plan.withIndex()) {
                val (f, nn) = pair
                val t = File(f.parentFile, ".kayx-rn-${System.nanoTime()}-$idx")
                check(f.renameTo(t)) { "Rename failed: ${f.name}" }
                done.add(Triple(t, File(f.parentFile, nn), f))
            }
            for (x in done) { check(x.first.renameTo(x.second)) { "Rename failed: ${x.second.name}" }; finished.add(x.second) }
            plan.map { (source, newName) -> source to File(source.parentFile, newName) }
        } catch (e: Exception) {
            // undo: nothing may stay behind under a temporary name
            for (x in done) if (x.second in finished) x.second.renameTo(x.first)
            for (x in done) x.first.renameTo(x.third)
            throw e
        }
    }


}
