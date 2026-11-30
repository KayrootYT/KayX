package com.kayx.manager.feature.filebrowser

/** Small deterministic smoke suite; quality is reviewed by a human, not inferred from speed. */
internal object OfflineHindiBenchmark {
    val prompts: List<String> = listOf(
        "नमस्ते KayX, तुम क्या कर सकते हो?",
        "मेरी डाउनलोड की हुई सबसे नई PDF रिपोर्ट ढूँढो।",
        "Is PDF ko Backup folder mein copy kar do, pehle confirm karna.",
        "पुरानी duplicate files ढूँढकर सिर्फ उनकी सूची दिखाओ, delete मत करना।",
        "अगर दो files का नाम एक जैसा है तो क्या करोगे?",
        "Explain in simple Hindi what offline AI means."
    )
    data class Sample(val prompt: String, val response: String, val tokensPerSecond: Double, val elapsedMs: Long)
    fun summarize(samples: List<Sample>): String {
        if (samples.isEmpty()) return "No benchmark samples completed."
        val valid = samples.mapNotNull { it.tokensPerSecond.takeIf { speed -> speed.isFinite() && speed >= 0.0 } }
        val average = if (valid.isEmpty()) 0.0 else valid.average()
        val passed = samples.count { it.response.isNotBlank() }
        return "Hindi benchmark: $passed/${samples.size} responses · avg ${"%.1f".format(java.util.Locale.ROOT, average)} tokens/sec"
    }
}
