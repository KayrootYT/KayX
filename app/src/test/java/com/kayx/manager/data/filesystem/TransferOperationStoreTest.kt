package com.kayx.manager.data.filesystem

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransferOperationStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun operation(state: TransferOperationStore.OperationState = TransferOperationStore.OperationState.QUEUED) =
        TransferOperationStore.Operation(
            id = "op-001",
            destinationKey = "local:/storage/emulated/0/Download",
            moving = false,
            conflictPolicy = Conflict.KEEP_BOTH,
            createdAtMillis = 123456789L,
            state = state,
            items = listOf(
                TransferOperationStore.Item("local:/source/a.txt"),
                TransferOperationStore.Item("local:/source/b.txt")
            )
        )

    @Test fun persistsQueueAcrossStoreRecreation() {
        val directory = temporaryFolder.newFolder()
        val first = TransferOperationStore(directory)
        assertTrue(first.enqueue(operation()))
        val restored = TransferOperationStore(directory).list()
        assertEquals(listOf(operation()), restored)
    }

    @Test fun refusesDuplicateOperationIdsAndQueueOverflow() {
        val store = TransferOperationStore(temporaryFolder.newFolder())
        assertTrue(store.enqueue(operation()))
        assertFalse(store.enqueue(operation()))
        assertEquals(1, store.list().size)
    }

    @Test fun convertsRunningOperationAndItemToNeedsReviewAfterRestart() {
        val directory = temporaryFolder.newFolder()
        val store = TransferOperationStore(directory)
        val running = operation(TransferOperationStore.OperationState.RUNNING).copy(
            items = listOf(
                TransferOperationStore.Item("local:/source/a.txt", TransferOperationStore.ItemState.COMPLETED, 120L),
                TransferOperationStore.Item("local:/source/b.txt", TransferOperationStore.ItemState.RUNNING, 64L)
            )
        )
        assertTrue(store.enqueue(operation()))
        assertTrue(store.update(running))

        val recovered = TransferOperationStore(directory).recoverInterrupted().single()

        assertEquals(TransferOperationStore.OperationState.NEEDS_REVIEW, recovered.state)
        assertEquals(TransferOperationStore.ItemState.COMPLETED, recovered.items[0].state)
        assertEquals(TransferOperationStore.ItemState.NEEDS_REVIEW, recovered.items[1].state)
        assertEquals(64L, recovered.items[1].bytesCopied)
    }

    @Test fun convertsPausedAndCancelRequestedOperationsToNeedsReviewAfterRestart() {
        val directory = temporaryFolder.newFolder()
        val store = TransferOperationStore(directory)
        val inFlightStates = listOf(
            TransferOperationStore.OperationState.PAUSED,
            TransferOperationStore.OperationState.CANCEL_REQUESTED
        )
        inFlightStates.forEachIndexed { index, state ->
            val queued = operation().copy(id = "op-$index")
            assertTrue(store.enqueue(queued))
            val interrupted = queued.copy(
                state = state,
                items = listOf(
                    TransferOperationStore.Item(
                        "local:/source/a.txt",
                        TransferOperationStore.ItemState.RUNNING,
                        32L
                    ),
                    TransferOperationStore.Item("local:/source/b.txt")
                )
            )
            assertTrue(store.update(interrupted))
        }

        val recovered = TransferOperationStore(directory).recoverInterrupted()

        inFlightStates.indices.forEach { index ->
            val operation = recovered.single { it.id == "op-$index" }
            assertEquals(TransferOperationStore.OperationState.NEEDS_REVIEW, operation.state)
            assertEquals(TransferOperationStore.ItemState.NEEDS_REVIEW, operation.items[0].state)
            assertEquals(TransferOperationStore.ItemState.PENDING, operation.items[1].state)
            assertEquals(32L, operation.items[0].bytesCopied)
        }
    }

    @Test fun leavesQueuedAndTerminalOperationsUntouchedDuringRecovery() {
        val directory = temporaryFolder.newFolder()
        val store = TransferOperationStore(directory)
        assertTrue(store.enqueue(operation()))
        val terminalQueued = operation().copy(id = "op-done")
        assertTrue(store.enqueue(terminalQueued))
        val terminal = terminalQueued.copy(state = TransferOperationStore.OperationState.COMPLETED)
        assertTrue(store.update(terminal))
        assertTrue(store.enqueue(operation().copy(id = "op-other")))
        val recovered = store.recoverInterrupted()
        assertEquals(TransferOperationStore.OperationState.QUEUED, recovered.first { it.id == "op-001" }.state)
        assertEquals(TransferOperationStore.OperationState.COMPLETED, recovered.first { it.id == "op-done" }.state)
    }

    @Test fun removesOnlyRequestedOperation() {
        val store = TransferOperationStore(temporaryFolder.newFolder())
        assertTrue(store.enqueue(operation()))
        assertTrue(store.enqueue(operation().copy(id = "op-002")))
        assertTrue(store.remove("op-001"))
        assertFalse(store.remove("missing"))
        assertEquals(listOf("op-002"), store.list().map { it.id })
    }

    @Test fun evictsTerminalHistoryButNeverActiveOperationsAtCapacity() {
        val directory = temporaryFolder.newFolder()
        val store = TransferOperationStore(directory)
        val queued = (0 until 50).map { index -> operation().copy(id = "op-$index") }
        queued.forEach { assertTrue(store.enqueue(it)) }
        assertTrue(store.update(queued.first().copy(state = TransferOperationStore.OperationState.COMPLETED)))

        assertTrue(store.enqueue(operation().copy(id = "op-new")))
        val ids = store.list().map { it.id }
        assertEquals(50, ids.size)
        assertFalse("op-0" in ids)
        assertTrue("op-new" in ids)
    }

    @Test
    fun cancelledOperationRemainsTerminalDuringRestartRecovery() {
        val directory = temporaryFolder.newFolder()
        val store = TransferOperationStore(directory)
        val queued = operation()
        assertTrue(store.enqueue(queued))
        val cancelled = queued.copy(
            state = TransferOperationStore.OperationState.CANCELLED,
            items = queued.items.map { it.copy(state = TransferOperationStore.ItemState.FAILED) }
        )
        assertTrue(store.update(cancelled))

        val recovered = TransferOperationStore(directory).recoverInterrupted().single()

        assertEquals(TransferOperationStore.OperationState.CANCELLED, recovered.state)
        assertTrue(recovered.items.all { it.state != TransferOperationStore.ItemState.RUNNING &&
            it.state != TransferOperationStore.ItemState.NEEDS_REVIEW })
    }

}
