package com.kayx.manager

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WifiShareHistoryStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test fun persistsSentAndReceivedEntriesAcrossStoreRecreation() {
        val directory = temporaryFolder.newFolder()
        val sent = temporaryFolder.newFile("sent.zip").apply { writeText("sent-data") }
        val received = temporaryFolder.newFile("received.jpg").apply { writeText("image-data") }

        val first = WifiShareHistoryStore(directory)
        first.add(sent, "sent")
        first.add(received, "received")

        val restored = WifiShareHistoryStore(directory).list()
        assertEquals(2, restored.size)
        assertEquals("received", restored[0].direction)
        assertEquals(received.absolutePath, restored[0].path)
        assertEquals("sent", restored[1].direction)
        assertEquals(sent.absolutePath, restored[1].path)
    }

    @Test fun updatesPathAndSizeAfterRenameOrMove() {
        val directory = temporaryFolder.newFolder()
        val source = temporaryFolder.newFile("before.txt").apply { writeText("old") }
        val target = temporaryFolder.newFile("after.txt").apply { writeText("new-content") }
        val store = WifiShareHistoryStore(directory)
        store.add(source, "received")
        val entry = store.list().single()

        store.updatePath(entry.id, target)

        val updated = WifiShareHistoryStore(directory).list().single()
        assertEquals(target.absolutePath, updated.path)
        assertEquals(target.length(), updated.size)
        assertEquals(entry.id, updated.id)
    }

    @Test fun removesOnlyRequestedHistoryEntryWithoutDeletingOriginalFile() {
        val directory = temporaryFolder.newFolder()
        val first = temporaryFolder.newFile("first.txt")
        val second = temporaryFolder.newFile("second.txt")
        val store = WifiShareHistoryStore(directory)
        store.add(first, "sent")
        store.add(second, "received")
        val firstEntry = store.list().first { it.path == first.absolutePath }

        store.remove(firstEntry.id)

        assertEquals(listOf(second.absolutePath), WifiShareHistoryStore(directory).list().map { it.path })
        assertTrue(first.exists())
    }

    @Test fun capsHistoryAtFiveHundredNewestEntries() {
        val directory = temporaryFolder.newFolder()
        val store = WifiShareHistoryStore(directory)
        repeat(505) { index ->
            val file = File(temporaryFolder.root, "item-$index.bin").apply { writeText(index.toString()) }
            store.add(file, if (index % 2 == 0) "sent" else "received")
        }

        val entries = WifiShareHistoryStore(directory).list()
        assertEquals(500, entries.size)
        assertFalse(entries.any { it.name == "item-0.bin" })
        assertTrue(entries.any { it.name == "item-504.bin" })
    }

    @Test fun ignoresUnknownIdsAndRejectsUnknownTransferDirections() {
        val directory = temporaryFolder.newFolder()
        val file = temporaryFolder.newFile("entry.txt")
        val store = WifiShareHistoryStore(directory)
        store.add(file, "sent")
        val before = store.list().single()

        store.updatePath("missing", temporaryFolder.newFile("unused.txt"))
        store.remove("missing")

        assertEquals(before, store.list().single())
        val error = runCatching { store.add(file, "other") }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test fun malformedHistoryDoesNotCrashScreenAndCanBeReplaced() {
        val directory = temporaryFolder.newFolder()
        File(directory, "wifi-share-history.json").writeText("{broken")
        val store = WifiShareHistoryStore(directory)
        assertTrue(store.list().isEmpty())

        val file = temporaryFolder.newFile("recovered.txt")
        store.add(file, "received")
        assertEquals(file.absolutePath, WifiShareHistoryStore(directory).list().single().path)
    }
}
