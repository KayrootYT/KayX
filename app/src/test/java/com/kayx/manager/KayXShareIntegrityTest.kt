package com.kayx.manager

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KayXShareIntegrityTest {
    @Test
    fun sha256MatchesKnownVector() {
        val file = File.createTempFile("kayx-share-sha-", ".tmp")
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                calculateKayXShareSha256(file)
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun sha256ChangesWhenFileContentChanges() {
        val file = File.createTempFile("kayx-share-sha-", ".tmp")
        try {
            file.writeText("first payload")
            val first = calculateKayXShareSha256(file)
            file.writeText("second payload")
            val second = calculateKayXShareSha256(file)
            assertTrue(first != second)
        } finally {
            file.delete()
        }
    }
}
