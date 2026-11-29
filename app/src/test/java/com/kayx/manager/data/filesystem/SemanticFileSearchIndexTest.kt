package com.kayx.manager.data.filesystem

import com.kayx.manager.domain.model.FileItem
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SemanticFileSearchIndexTest {
    @Test
    fun matchesRelatedConceptsWithoutReadingFileContents() {
        val root = createTempDir(prefix = "kayx-semantic-")
        try {
            val items = listOf(
                FileItem(File(root, "vacation-photo.jpg").path, "vacation-photo.jpg", false, 120L, 10L, false),
                FileItem(File(root, "meeting-notes.txt").path, "meeting-notes.txt", false, 80L, 10L, false),
                FileItem(File(root, "budget.xlsx").path, "budget.xlsx", false, 90L, 10L, false)
            )
            val result = SemanticFileSearchIndex(File(root, "vectors.bin")).rank(items, "holiday pictures")
            assertEquals(listOf("vacation-photo.jpg"), result.items.map { it.name })
        } finally { root.deleteRecursively() }
    }

    @Test
    fun persistsAndReloadsVectorIndex() {
        val root = createTempDir(prefix = "kayx-semantic-persist-")
        try {
            val file = File(root, "song.mp3")
            val item = FileItem(file.path, file.name, false, 12L, 99L, false)
            val indexFile = File(root, "vectors.bin")
            assertEquals(listOf("song.mp3"), SemanticFileSearchIndex(indexFile).rank(listOf(item), "music").items.map { it.name })
            assertTrue(indexFile.isFile)
            assertEquals(listOf("song.mp3"), SemanticFileSearchIndex(indexFile).rank(listOf(item), "audio").items.map { it.name })
        } finally { root.deleteRecursively() }
    }

    @Test
    fun refreshesVectorWhenMetadataChanges() {
        val root = createTempDir(prefix = "kayx-semantic-refresh-")
        try {
            val index = SemanticFileSearchIndex(File(root, "vectors.bin"))
            val old = FileItem(File(root, "photo.jpg").path, "photo.jpg", false, 1L, 1L, false)
            assertEquals(1, index.rank(listOf(old), "picture").items.size)
            val changed = old.copy(name = "invoice.pdf", size = 2L, modified = 2L)
            assertTrue(index.rank(listOf(changed), "invoice").items.any { it.name == "invoice.pdf" })
            assertTrue(index.rank(listOf(changed), "picture").items.isEmpty())
        } finally { root.deleteRecursively() }
    }
}
