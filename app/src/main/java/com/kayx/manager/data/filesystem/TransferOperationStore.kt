package com.kayx.manager.data.filesystem

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * Durable queue metadata for transfer operations.
 *
 * A RUNNING item found after process restart is changed to NEEDS_REVIEW, never replayed
 * automatically. SAF providers may have committed a destination before the process died;
 * blind retries can duplicate data or make a move destructive.
 */
internal class TransferOperationStore(private val directory: File) {
    enum class OperationState { QUEUED, RUNNING, PAUSED, CANCEL_REQUESTED, CANCELLED, FAILED, NEEDS_REVIEW, COMPLETED }
    enum class ItemState { PENDING, RUNNING, COMPLETED, SKIPPED, FAILED, NEEDS_REVIEW }

    data class Item(
        val sourceKey: String,
        val state: ItemState = ItemState.PENDING,
        val bytesCopied: Long = 0L
    )

    data class Operation(
        val id: String,
        val destinationKey: String,
        val moving: Boolean,
        val conflictPolicy: Conflict,
        val createdAtMillis: Long,
        val state: OperationState,
        val items: List<Item>
    )

    private val file = File(directory, FILE_NAME)
    private val backup = File(directory, "$FILE_NAME.bak")
    private val temp = File(directory, "$FILE_NAME.tmp")

    @Synchronized fun list(): List<Operation> = read()

    @Synchronized fun enqueue(operation: Operation): Boolean {
        validate(operation)
        val current = read()
        if (current.any { it.id == operation.id }) return false
        if (operation.state != OperationState.QUEUED ||
            operation.items.any { it.state != ItemState.PENDING || it.bytesCopied != 0L }) return false
        val terminal = setOf(OperationState.COMPLETED, OperationState.CANCELLED, OperationState.FAILED)
        val active = current.filterNot { it.state in terminal }
        if (active.size >= MAX_OPERATIONS) return false
        // Retain history until the bounded queue fills; then evict terminal records only.
        // Never discard a RUNNING, PAUSED or NEEDS_REVIEW operation to make room.
        val retained = if (current.size >= MAX_OPERATIONS) active else current
        return write(retained + operation)
    }

    @Synchronized fun update(operation: Operation): Boolean {
        validate(operation)
        val current = read()
        val index = current.indexOfFirst { it.id == operation.id }
        if (index < 0) return false
        val next = current.toMutableList().also { it[index] = operation }
        return write(next)
    }

    /** Convert uncertain in-flight work into a manual-review state after process death. */
    @Synchronized fun recoverInterrupted(): List<Operation> {
        val current = read()
        var changed = false
        val recovered = current.map { operation ->
            // PAUSED and CANCEL_REQUESTED are also in-flight states. If the process died,
            // the in-memory control/worker no longer exists, so neither state can safely
            // remain actionable or be replayed. Require manual inspection just like RUNNING.
            val interruptedState = operation.state == OperationState.RUNNING ||
                operation.state == OperationState.PAUSED ||
                operation.state == OperationState.CANCEL_REQUESTED
            if (!interruptedState && operation.items.none { it.state == ItemState.RUNNING }) return@map operation
            changed = true
            operation.copy(
                state = OperationState.NEEDS_REVIEW,
                items = operation.items.map { item ->
                    if (item.state == ItemState.RUNNING) item.copy(state = ItemState.NEEDS_REVIEW) else item
                }
            )
        }
        // If durable recovery cannot be committed, expose the original RUNNING marker.
        // Callers must treat it as unresolved rather than assuming the in-memory rewrite stuck.
        if (changed && !write(recovered)) return current
        return recovered
    }

    @Synchronized fun remove(id: String): Boolean {
        val current = read()
        val next = current.filterNot { it.id == id }
        if (next.size == current.size) return false
        return write(next)
    }

    @Synchronized fun clear() {
        file.delete()
        backup.delete()
        temp.delete()
    }

    private fun validate(operation: Operation) {
        require(operation.id.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        require(operation.destinationKey.isNotBlank() && operation.destinationKey.length <= MAX_FIELD_CHARS)
        require(operation.createdAtMillis > 0L)
        require(operation.items.isNotEmpty() && operation.items.size <= MAX_ITEMS)
        require(operation.items.all {
            it.sourceKey.isNotBlank() && it.sourceKey.length <= MAX_FIELD_CHARS && it.bytesCopied >= 0L
        })
    }

    private fun write(operations: List<Operation>): Boolean = runCatching {
        require(operations.size <= MAX_OPERATIONS)
        val bytes = ByteArrayOutputStream().use { buffer ->
            DataOutputStream(buffer).use { out ->
                out.writeInt(MAGIC)
                out.writeInt(VERSION)
                out.writeInt(operations.size)
                operations.forEach { operation ->
                    validate(operation)
                    out.writeUTF(operation.id)
                    out.writeUTF(operation.destinationKey)
                    out.writeBoolean(operation.moving)
                    out.writeUTF(operation.conflictPolicy.name)
                    out.writeLong(operation.createdAtMillis)
                    out.writeUTF(operation.state.name)
                    out.writeInt(operation.items.size)
                    operation.items.forEach { item ->
                        out.writeUTF(item.sourceKey)
                        out.writeUTF(item.state.name)
                        out.writeLong(item.bytesCopied)
                    }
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

    private fun read(): List<Operation> {
        fun parse(candidate: File): List<Operation>? {
            if (!candidate.isFile || candidate.length() !in 1..MAX_BYTES.toLong()) return null
            val bytes = runCatching { candidate.readBytes() }.getOrNull() ?: return null
            return runCatching {
                DataInputStream(ByteArrayInputStream(bytes)).use { input ->
                    require(input.readInt() == MAGIC && input.readInt() == VERSION)
                    val count = input.readInt().also { require(it in 0..MAX_OPERATIONS) }
                    val operations = List(count) {
                        val id = input.readUTF()
                        val destination = input.readUTF()
                        val moving = input.readBoolean()
                        val policy = Conflict.valueOf(input.readUTF())
                        val created = input.readLong()
                        val state = OperationState.valueOf(input.readUTF())
                        val itemCount = input.readInt().also { require(it in 1..MAX_ITEMS) }
                        val items = List(itemCount) {
                            Item(input.readUTF(), ItemState.valueOf(input.readUTF()), input.readLong())
                        }
                        Operation(id, destination, moving, policy, created, state, items).also(::validate)
                    }
                    require(operations.map { it.id }.distinct().size == operations.size)
                    require(input.available() == 0)
                    operations
                }
            }.getOrNull()
        }

        val primary = parse(file)
        if (primary != null) { backup.delete(); return primary }
        val recovered = parse(backup) ?: return emptyList()
        file.delete()
        if (backup.renameTo(file)) return recovered
        return recovered
    }

    private companion object {
        const val FILE_NAME = "transfer-operations.bin"
        const val MAGIC = 0x4B585451 // KXTQ
        const val VERSION = 1
        const val MAX_OPERATIONS = 50
        const val MAX_ITEMS = 10_000
        const val MAX_FIELD_CHARS = 32_768
        const val MAX_BYTES = 8 * 1024 * 1024
    }
}
