package com.kayx.manager.data.filesystem

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TransferCommandStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun missingCommandDefaultsToRunAndCommandsSurviveRecreation() {
        val directory = temporaryFolder.newFolder()
        val first = TransferCommandStore(directory)

        assertEquals(TransferCommandStore.Command.RUN, first.command("op-001"))
        assertTrue(first.set("op-001", TransferCommandStore.Command.PAUSE))

        assertEquals(
            TransferCommandStore.Command.PAUSE,
            TransferCommandStore(directory).command("op-001")
        )
    }

    @Test fun commandsAreIsolatedByOperationId() {
        val store = TransferCommandStore(temporaryFolder.newFolder())

        assertTrue(store.set("op-001", TransferCommandStore.Command.PAUSE))
        assertTrue(store.set("op-002", TransferCommandStore.Command.CANCEL))

        assertEquals(TransferCommandStore.Command.PAUSE, store.command("op-001"))
        assertEquals(TransferCommandStore.Command.CANCEL, store.command("op-002"))
        assertEquals(TransferCommandStore.Command.RUN, store.command("op-003"))
    }

    @Test fun latestCommandReplacesPreviousCommand() {
        val store = TransferCommandStore(temporaryFolder.newFolder())

        assertTrue(store.set("op-001", TransferCommandStore.Command.PAUSE))
        assertTrue(store.set("op-001", TransferCommandStore.Command.RUN))
        assertEquals(TransferCommandStore.Command.RUN, store.command("op-001"))
        assertTrue(store.set("op-001", TransferCommandStore.Command.CANCEL))
        assertEquals(TransferCommandStore.Command.CANCEL, store.command("op-001"))
    }

    @Test fun clearingOneOperationDoesNotChangeOtherCommands() {
        val store = TransferCommandStore(temporaryFolder.newFolder())
        assertTrue(store.set("op-001", TransferCommandStore.Command.PAUSE))
        assertTrue(store.set("op-002", TransferCommandStore.Command.CANCEL))

        assertTrue(store.clear("op-001"))
        assertEquals(TransferCommandStore.Command.RUN, store.command("op-001"))
        assertEquals(TransferCommandStore.Command.CANCEL, store.command("op-002"))
        assertTrue(store.clear("missing"))
    }

    @Test fun refusesMoreThanFiftyDistinctPendingCommands() {
        val store = TransferCommandStore(temporaryFolder.newFolder())
        repeat(50) { index ->
            assertTrue(store.set("op-$index", TransferCommandStore.Command.PAUSE))
        }

        assertFalse(store.set("op-overflow", TransferCommandStore.Command.CANCEL))
        assertEquals(TransferCommandStore.Command.RUN, store.command("op-overflow"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnsafeOperationIds() {
        TransferCommandStore(temporaryFolder.newFolder()).command("../outside")
    }
}
