package com.kayx.manager.feature.filebrowser

import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineHindiBenchmarkTest {
    @Test fun benchmarkContainsHindiAndHinglishPrompts() {
        assertTrue(OfflineHindiBenchmark.prompts.any { it.contains("मेरी डाउनलोड") })
        assertTrue(OfflineHindiBenchmark.prompts.any { it.contains("folder") })
    }
    @Test fun summaryReportsCompletedSamplesAndAverageSpeed() {
        val result = OfflineHindiBenchmark.summarize(listOf(
            OfflineHindiBenchmark.Sample("नमस्ते", "नमस्ते!", 10.0, 1000),
            OfflineHindiBenchmark.Sample("Hello", "Hi!", 20.0, 500)
        ))
        assertTrue(result.contains("2/2"))
        assertTrue(result.contains("15.0"))
    }
}
