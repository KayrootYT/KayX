package com.kayx.manager.data.filesystem

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageTransferWorkerPolicyTest {
    @Test fun onlyQueuedOperationsMayStart() {
        assertTrue(StorageTransferWorker.canStartQueuedTransfer(TransferOperationStore.OperationState.QUEUED))
        listOf(
            TransferOperationStore.OperationState.RUNNING,
            TransferOperationStore.OperationState.PAUSED,
            TransferOperationStore.OperationState.CANCEL_REQUESTED,
            TransferOperationStore.OperationState.CANCELLED,
            TransferOperationStore.OperationState.FAILED,
            TransferOperationStore.OperationState.NEEDS_REVIEW,
            TransferOperationStore.OperationState.COMPLETED
        ).forEach { assertFalse("Must not replay $it", StorageTransferWorker.canStartQueuedTransfer(it)) }
    }

    @Test fun uncertainInFlightStatesRequireManualReview() {
        listOf(
            TransferOperationStore.OperationState.RUNNING,
            TransferOperationStore.OperationState.PAUSED,
            TransferOperationStore.OperationState.CANCEL_REQUESTED
        ).forEach { assertTrue(StorageTransferWorker.requiresManualReview(it)) }
        listOf(
            TransferOperationStore.OperationState.QUEUED,
            TransferOperationStore.OperationState.CANCELLED,
            TransferOperationStore.OperationState.FAILED,
            TransferOperationStore.OperationState.NEEDS_REVIEW,
            TransferOperationStore.OperationState.COMPLETED
        ).forEach { assertFalse(StorageTransferWorker.requiresManualReview(it)) }
    }
    @Test fun explicitCancelBeforeWorkerStartIsTerminalNotManualReview() {
        listOf(
            TransferOperationStore.OperationState.QUEUED,
            TransferOperationStore.OperationState.CANCEL_REQUESTED
        ).forEach { state ->
            assertTrue(StorageTransferWorker.shouldFinalizeCancelBeforeStart(
                state, TransferCommandStore.Command.CANCEL
            ))
        }
        assertFalse(StorageTransferWorker.shouldFinalizeCancelBeforeStart(
            TransferOperationStore.OperationState.QUEUED, TransferCommandStore.Command.RUN
        ))
        assertFalse(StorageTransferWorker.shouldFinalizeCancelBeforeStart(
            TransferOperationStore.OperationState.RUNNING, TransferCommandStore.Command.CANCEL
        ))
    }

}
