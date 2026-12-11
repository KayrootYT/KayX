package com.kayx.manager.data.filesystem

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Durable user intent for a transfer that may outlive its UI process.
 *
 * This store deliberately records commands only; it does not execute or replay transfers.
 * A foreground worker can poll it at safe copy checkpoints. Missing records mean RUN.
 */
internal class TransferCommandStore(private val directory: File) {
    enum class Command { RUN, PAUSE, CANCEL }

    private data class Entry(val operationId: String, val command: Command, val updatedAtMillis: Long)

    private val file = File(directory, FILE_NAME)
    private val backup = File(directory, "$FILE_NAME.bak")
    private val temp = File(directory, "$FILE_NAME.tmp")

    @Synchronized
    fun command(operationId: String): Command {
        requireValidId(operationId)
        return read().firstOrNull { it.operationId == operationId }?.command ?: Command.RUN
    }

    @Synchronized
    fun set(operationId: String, command: Command): Boolean {
        requireValidId(operationId)
        val current = read().toMutableList()
        val index = current.indexOfFirst { it.operationId == operationId }
        val entry = Entry(operationId, command, System.currentTimeMillis())
        if (index >= 0) current[index] = entry else {
            if (current.size >= MAX_ENTRIES) return false
            current += entry
        }
        return write(current)
    }

    @Synchronized
    fun clear(operationId: String): Boolean {
        requireValidId(operationId)
        val current = read()
        val next = current.filterNot { it.operationId == operationId }
        if (next.size == current.size) return true
        return write(next)
    }

    private fun requireValidId(value: String) {
        require(value.matches(Regex("[A-Za-z0-9_-]{1,64}"))) { "Invalid transfer operation ID" }
    }

    private fun write(entries: List<Entry>): Boolean = runCatching {
        require(entries.size <= MAX_ENTRIES)
        require(entries.map { it.operationId }.distinct().size == entries.size)
        val bytes = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { output ->
                output.writeInt(MAGIC)
                output.writeInt(VERSION)
                output.writeInt(entries.size)
                entries.forEach { entry ->
                    requireValidId(entry.operationId)
                    output.writeUTF(entry.operationId)
                    output.writeUTF(entry.command.name)
                    output.writeLong(entry.updatedAtMillis)
                }
            }
            buffer.toByteArray()
        }
        require(bytes.size <= MAX_BYTES)
        directory.mkdirs()
        FileOutputStream(temp).use { stream ->
            stream.write(bytes)
            stream.flush()
            stream.fd.sync()
        }
        backup.delete()
        val hadPrimary = file.exists()
        if (hadPrimary) check(file.renameTo(backup))
        try {
            check(temp.renameTo(file))
            backup.delete()
        } catch (failure: Throwable) {
            if (hadPrimary && backup.exists()) check(backup.renameTo(file))
            throw failure
        }
        true
    }.getOrDefault(false)

    private fun read(): List<Entry> {
        fun parse(candidate: File): List<Entry>? {
            if (!candidate.isFile || candidate.length() !in 1..MAX_BYTES.toLong()) return null
            val bytes = runCatching { candidate.readBytes() }.getOrNull() ?: return null
            return runCatching {
                DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                    require(input.readInt() == MAGIC && input.readInt() == VERSION)
                    val count = input.readInt().also { require(it in 0..MAX_ENTRIES) }
                    val entries = List(count) {
                        val id = input.readUTF().also(::requireValidId)
                        val command = Command.valueOf(input.readUTF())
                        val updated = input.readLong().also { require(it > 0L) }
                        Entry(id, command, updated)
                    }
                    require(entries.map { it.operationId }.distinct().size == entries.size)
                    require(input.available() == 0)
                    entries
                }
            }.getOrNull()
        }

        val primary = parse(file)
        if (primary != null) {
            backup.delete()
            return primary
        }
        val recovered = parse(backup) ?: return emptyList()
        file.delete()
        if (backup.renameTo(file)) return recovered
        return recovered
    }

    private companion object {
        const val FILE_NAME = "transfer-commands.bin"
        const val MAGIC = 0x4B585443 // KXTC
        const val VERSION = 1
        const val MAX_ENTRIES = 50
        const val MAX_BYTES = 16 * 1024
    }
}
