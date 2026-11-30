package com.kayx.manager.data.storage

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class OfflineVectorIndexTest {
    @Test fun cosineRanksClosestVectorFirst() {
        val index = OfflineVectorIndex(dimensions = 8)
        index.put("similar", floatArrayOf(1f, 0.9f, 0f, 0f, 0f, 0f, 0f, 0f))
        index.put("different", floatArrayOf(0f, 0f, 0f, 0f, 1f, 1f, 0f, 0f))
        assertEquals("similar", index.search(floatArrayOf(1f, 1f, 0f, 0f, 0f, 0f, 0f, 0f)).first().id)
    }

    @Test fun rejectsWrongDimensionsNonFiniteAndZeroVectors() {
        val index = OfflineVectorIndex(dimensions = 8)
        assertThrows(IllegalArgumentException::class.java) { index.put("bad", floatArrayOf(1f)) }
        assertThrows(IllegalArgumentException::class.java) { index.put("nan", FloatArray(8) { Float.NaN }) }
        assertThrows(IllegalArgumentException::class.java) { index.put("zero", FloatArray(8)) }
    }

    @Test fun removesEntriesAndEnforcesEntryBound() {
        val index = OfflineVectorIndex(dimensions = 8, maxEntries = 2)
        index.put("one", FloatArray(8) { if (it == 0) 1f else 0f })
        index.put("two", FloatArray(8) { if (it == 1) 1f else 0f })
        index.put("three", FloatArray(8) { if (it == 2) 1f else 0f })
        assertEquals(2, index.size())
        assertFalse(index.remove("one"))
        assertTrue(index.remove("two"))
    }

    @Test fun persistsAndReloadsVectors() {
        val file = File.createTempFile("kayx-vector", ".bin")
        try {
            val original = OfflineVectorIndex(dimensions = 8)
            original.put("doc-1", floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f))
            original.save(file)
            val restored = OfflineVectorIndex(dimensions = 8)
            restored.load(file)
            assertEquals(1, restored.size())
            assertEquals("doc-1", restored.search(floatArrayOf(1f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)).first().id)
        } finally { file.delete() }
    }

    @Test fun corruptedIndexFailsClosed() {
        val file = File.createTempFile("kayx-vector-corrupt", ".bin")
        try {
            file.writeBytes(byteArrayOf(1, 2, 3, 4))
            val index = OfflineVectorIndex(dimensions = 8)
            index.load(file)
            assertEquals(0, index.size())
        } finally { file.delete() }
    }
}
