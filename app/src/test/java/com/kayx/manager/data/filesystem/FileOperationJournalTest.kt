package com.kayx.manager.data.filesystem

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class FileOperationJournalTest {
    @Test fun moveUndoSurvivesJournalRecreation() {
        val root = createTempDir(prefix = "kayx-undo-move-")
        try {
            val originalDir = File(root, "old").apply { mkdirs() }
            val newDir = File(root, "new").apply { mkdirs() }
            val original = File(originalDir, "note.txt").apply { writeText("payload") }
            val destination = File(newDir, "note.txt")
            assertTrue(original.renameTo(destination))

            FileOperationJournal(File(root, "private")).recordMove(original, destination)
            val restored = FileOperationJournal(File(root, "private")).undo().getOrThrow()

            assertEquals(FileOperationJournal.Kind.MOVE, restored.kind)
            assertEquals("payload", original.readText())
            assertFalse(destination.exists())
        } finally { root.deleteRecursively() }
    }

    @Test fun recordMovesCommitsBatchAndUndoRestoresInReverseOrder() {
        val root = createTempDir(prefix = "kayx-undo-move-batch-")
        try {
            val sourceA = File(root, "source-a.txt")
            val sourceB = File(root, "source-b.txt")
            val targetA = File(root, "target-a.txt").apply { writeText("A") }
            val targetB = File(root, "target-b.txt").apply { writeText("B") }
            val journal = FileOperationJournal(File(root, "private"))

            journal.recordMoves(listOf(sourceA to targetA, sourceB to targetB))

            assertEquals(2, journal.entries().size)
            assertEquals("MOVE", journal.undo().getOrThrow().kind.name)
            assertTrue(sourceB.isFile)
            assertEquals("B", sourceB.readText())
            assertEquals("MOVE", journal.undo().getOrThrow().kind.name)
            assertTrue(sourceA.isFile)
            assertEquals("A", sourceA.readText())
            assertTrue(journal.entries().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun recordMovesRejectsInvalidBatchWithoutPartialJournalWrites() {
        val root = createTempDir(prefix = "kayx-undo-move-invalid-")
        try {
            val journal = FileOperationJournal(File(root, "private"))
            val source = File(root, "source.txt")
            val destination = File(root, "destination.txt")
            assertTrue(runCatching { journal.recordMoves(emptyList()) }.isFailure)
            assertTrue(runCatching { journal.recordMoves(listOf(source to source)) }.isFailure)
            assertTrue(runCatching {
                journal.recordMoves((1..51).map { File(root, "s$it") to File(root, "d$it") })
            }.isFailure)
            assertTrue(journal.entries().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun batchRenameUndoRestoresSwappedNamesAtomically() {
        val root = createTempDir(prefix = "kayx-undo-rename-batch-")
        try {
            val a = File(root, "a.txt").apply { writeText("A") }
            val b = File(root, "b.txt").apply { writeText("B") }
            val temporary = File(root, "swap.tmp")
            assertTrue(a.renameTo(temporary))
            assertTrue(b.renameTo(a))
            assertTrue(temporary.renameTo(b))

            val journal = FileOperationJournal(File(root, "private"))
            journal.recordRenames(listOf(a to b, b to a))

            assertEquals("BATCH_RENAME", journal.undo().getOrThrow().kind.name)
            assertEquals("A", a.readText())
            assertEquals("B", b.readText())
            assertTrue(journal.entries().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun batchTrashIsOneJournalEntryAndRestoresAllItemsTogether() {
        val root = createTempDir(prefix = "kayx-undo-trash-batch-")
        try {
            val journal = FileOperationJournal(File(root, "private"))
            val ids = listOf("0123456789abcdef0123456789abcdef_payload", "abcdef0123456789abcdef0123456789_payload")
            journal.recordTrashes(ids)
            assertEquals(1, journal.entries().size)
            assertEquals(FileOperationJournal.Kind.BATCH_TRASH, journal.entries().single().kind)
            assertTrue(journal.undo().isFailure)
            assertEquals(1, journal.entries().size)
        } finally { root.deleteRecursively() }
    }

    @Test fun batchTrashRejectsUnsafeOrOversizedIdsWithoutWritingJournal() {
        val root = createTempDir(prefix = "kayx-undo-trash-invalid-")
        try {
            val journal = FileOperationJournal(File(root, "private"))
            assertTrue(runCatching { journal.recordTrashes(listOf("../escape")) }.isFailure)
            assertTrue(runCatching { journal.recordTrashes((1..501).map { "%032x_payload".format(it) }) }.isFailure)
            assertTrue(journal.entries().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun safRenameJournalSurvivesRecreation() {
        val root = createTempDir(prefix = "kayx-undo-saf-rename-")
        try {
            val tree = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
            val source = StorageLocation.Saf(tree, "Reports/old.txt")
            val destination = StorageLocation.Saf(tree, "Reports/new.txt")
            FileOperationJournal(File(root, "private")).recordSafRename(source, destination)
            val restored = FileOperationJournal(File(root, "private")).entries().single()
            assertEquals(FileOperationJournal.Kind.SAF_RENAME, restored.kind)
            assertEquals(source, StorageLocation.fromStableKey(restored.source))
            assertEquals(destination, StorageLocation.fromStableKey(restored.destination))
        } finally { root.deleteRecursively() }
    }

    @Test fun recordSafMovesCommitsBatchAndRejectsInvalidBatchAtomically() {
        val root = createTempDir(prefix = "kayx-undo-saf-move-batch-")
        try {
            val tree = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
            val journal = FileOperationJournal(File(root, "private"))
            val sourceA = StorageLocation.Saf(tree, "Reports/a.txt")
            val sourceB = StorageLocation.Saf(tree, "Reports/b.txt")
            val targetA = StorageLocation.Saf(tree, "Archive/a.txt")
            val targetB = StorageLocation.Saf(tree, "Archive/b.txt")

            assertTrue(runCatching { journal.recordSafMoves(emptyList()) }.isFailure)
            assertTrue(runCatching { journal.recordSafMoves(listOf(sourceA to sourceA)) }.isFailure)
            assertTrue(journal.entries().isEmpty())

            journal.recordSafMoves(listOf(sourceA to targetA, sourceB to targetB))
            assertEquals(2, journal.entries().size)
            assertTrue(journal.entries().all { it.kind == FileOperationJournal.Kind.SAF_MOVE })
            assertEquals(sourceA, StorageLocation.fromStableKey(journal.entries()[0].source))
            assertEquals(targetB, StorageLocation.fromStableKey(journal.entries()[1].destination))
        } finally { root.deleteRecursively() }
    }

    @Test fun safMoveJournalSurvivesRecreation() {
        val root = createTempDir(prefix = "kayx-undo-saf-move-")
        try {
            val tree = "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
            val source = StorageLocation.Saf(tree, "Reports/old.txt")
            val destination = StorageLocation.Saf(tree, "Archive/old.txt")
            FileOperationJournal(File(root, "private")).recordSafMove(source, destination)
            val restored = FileOperationJournal(File(root, "private")).entries().single()
            assertEquals(FileOperationJournal.Kind.SAF_MOVE, restored.kind)
            assertEquals(source, StorageLocation.fromStableKey(restored.source))
            assertEquals(destination, StorageLocation.fromStableKey(restored.destination))
        } finally { root.deleteRecursively() }
    }

    @Test fun copyUndoDeletesOnlyUnchangedCopy() {
        val root = createTempDir(prefix = "kayx-undo-copy-")
        try {
            val copied = File(root, "copy.txt").apply { writeText("original") }
            val journal = FileOperationJournal(File(root, "private"))
            assertTrue(journal.recordCopy(copied))
            copied.writeText("user-edited")
            assertTrue(journal.undo().isFailure)
            assertEquals("user-edited", copied.readText())
            assertEquals(1, journal.entries().size)
        } finally { root.deleteRecursively() }
    }

    @Test fun copyUndoRemovesUnmodifiedCopyAndConsumesEntry() {
        val root = createTempDir(prefix = "kayx-undo-copy-ok-")
        try {
            val copied = File(root, "copy.txt").apply { writeText("original") }
            val journal = FileOperationJournal(File(root, "private"))
            assertTrue(journal.recordCopy(copied))
            assertEquals(FileOperationJournal.Kind.COPY, journal.undo().getOrThrow().kind)
            assertFalse(copied.exists())
            assertTrue(journal.entries().isEmpty())
        } finally { root.deleteRecursively() }
    }

    @Test fun undoNeverOverwritesRecreatedOriginalPath() {
        val root = createTempDir(prefix = "kayx-undo-conflict-")
        try {
            val source = File(root, "source.txt")
            val destination = File(root, "destination.txt").apply { writeText("moved") }
            FileOperationJournal(File(root, "private")).apply {
                recordMove(source, destination)
            }
            source.writeText("new user data")
            assertTrue(FileOperationJournal(File(root, "private")).undo().isFailure)
            assertEquals("new user data", source.readText())
            assertEquals("moved", destination.readText())
        } finally { root.deleteRecursively() }
    }
    @Test fun recoversValidBackupWhenPrimaryJournalIsCorrupt() {
        val root = createTempDir(prefix = "kayx-undo-backup-")
        try {
            val source = File(root, "source.txt")
            val destination = File(root, "destination.txt").apply { writeText("moved") }
            val journalDir = File(root, "private")
            val journal = FileOperationJournal(journalDir)
            journal.recordMove(source, destination)

            val primary = File(journalDir, "file-operations.undo")
            val backup = File(journalDir, "file-operations.undo.bak")
            assertTrue(primary.copyTo(backup).exists())
            primary.writeText("corrupt-primary")

            val recovered = FileOperationJournal(journalDir).entries()

            assertEquals(1, recovered.size)
            assertEquals(FileOperationJournal.Kind.MOVE, recovered.single().kind)
            assertTrue(primary.isFile)
            assertFalse(backup.exists())
        } finally { root.deleteRecursively() }
    }

}
