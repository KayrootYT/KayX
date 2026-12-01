package com.kayx.manager.data.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EditorDraftStoreTest {
    private fun tempDir(): File = kotlin.io.path.createTempDirectory("kayx-editor-draft-test").toFile()

    @Test fun savesAndReadsDraftBoundToOriginalContent() {
        val root = tempDir()
        try {
            EditorDraftStore.save(root, "/storage/emulated/0/notes.txt", "original", "edited", 1234L)
            val draft = EditorDraftStore.read(root, "/storage/emulated/0/notes.txt")
            assertNotNull(draft)
            assertEquals("edited", draft!!.text)
            assertEquals(1234L, draft.updatedAtMillis)
            assertTrue(EditorDraftStore.matchesBase(draft, "original"))
            assertFalse(EditorDraftStore.matchesBase(draft, "changed on disk"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun draftsAreIsolatedByKeyAndCanBeCleared() {
        val root = tempDir()
        try {
            EditorDraftStore.save(root, "one", "base", "draft one")
            EditorDraftStore.save(root, "two", "base", "draft two")
            assertEquals("draft one", EditorDraftStore.read(root, "one")!!.text)
            assertEquals("draft two", EditorDraftStore.read(root, "two")!!.text)
            EditorDraftStore.clear(root, "one")
            assertNull(EditorDraftStore.read(root, "one"))
            assertEquals("draft two", EditorDraftStore.read(root, "two")!!.text)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun rejectsDraftsLargerThanEditorLimit() {
        val root = tempDir()
        try {
            val oversized = "x".repeat(EditorDraftStore.MAX_DRAFT_BYTES + 1)
            assertTrue(runCatching { EditorDraftStore.save(root, "large", "", oversized) }.isFailure)
            assertNull(EditorDraftStore.read(root, "large"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun corruptOrIncompleteDraftIsDiscardedSafely() {
        val root = tempDir()
        try {
            EditorDraftStore.save(root, "broken", "base", "draft")
            val directory = File(root, "editor-drafts")
            directory.listFiles()!!.first { it.name.endsWith(".properties") }.writeText("broken metadata")
            assertNull(EditorDraftStore.read(root, "broken"))
            assertTrue(directory.listFiles().orEmpty().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun blankKeysAreRejectedForSaveAndIgnoredForRead() {
        val root = tempDir()
        try {
            assertTrue(runCatching { EditorDraftStore.save(root, " ", "", "draft") }.isFailure)
            assertNull(EditorDraftStore.read(root, " "))
            EditorDraftStore.clear(root, " ")
        } finally {
            root.deleteRecursively()
        }
    }
}
