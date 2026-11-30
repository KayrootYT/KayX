package com.kayx.manager.data.storage

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineEmbeddingProviderTest {
    private class FakeProvider : OfflineEmbeddingProvider {
        override val providerId = "test-embedding-v1"
        override suspend fun embed(text: String): FloatArray =
            FloatArray(8) { if (text.contains("invoice", ignoreCase = true) && it == 0) 1f else if (it == 1) 0.1f else 0f }
    }

    @Test fun providerEmbedsTextAndVectorIndexSearchesIt() = runBlocking {
        val provider = FakeProvider()
        val index = OfflineVectorIndex(dimensions = 8)
        index.putText("invoice.pdf#0", "invoice total amount", provider)
        index.putText("photo.jpg#0", "holiday beach picture", object : OfflineEmbeddingProvider {
            override val providerId = "test-other-v1"
            override suspend fun embed(text: String) = FloatArray(8) { if (it == 7) 1f else 0f }
        })
        val hits = index.searchText("invoice bill", provider)
        assertEquals("invoice.pdf#0", hits.first().id)
        assertTrue(hits.first().score > 0.99f)
    }

    @Test fun providerInputIsBounded() = runBlocking {
        val provider = FakeProvider()
        val index = OfflineVectorIndex(dimensions = 8)
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            runBlocking { index.putText("too-long", "x".repeat(120_001), provider) }
        }
        Unit
    }
}
