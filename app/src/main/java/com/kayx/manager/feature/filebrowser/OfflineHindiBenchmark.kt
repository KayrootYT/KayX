package com.kayx.manager.feature.filebrowser

/** Repeatable on-device language smoke and latency suite; quality still needs human review. */
internal object OfflineHindiBenchmark {
    val prompts: List<String> = listOf(
        "नमस्ते KayX, तुम क्या कर सकते हो?",
        "मेरी डाउनलोड की हुई सबसे नई PDF रिपोर्ट ढूँढो।",
        "Is PDF ko Backup folder mein copy kar do, pehle confirm karna.",
        "पुरानी duplicate files ढूँढकर सिर्फ उनकी सूची दिखाओ, delete मत करना।",
        "अगर दो files का नाम एक जैसा है तो क्या करोगे?",
        "Explain in simple Hindi what offline AI means.",
        "हिंदी में विस्तार से समझाओ कि फोन की स्टोरेज में duplicate files कैसे पहचानोगे, किन बातों की जाँच करोगे और बिना अनुमति कोई फाइल delete क्यों नहीं करनी चाहिए।"
    )
    data class Sample(val prompt: String, val response: String, val tokensPerSecond: Double, val elapsedMs: Long)
    fun summarize(samples: List<Sample>, modelSizeMb: Long = 0L, loadTimeMs: Long? = null): String {
        if (samples.isEmpty()) return "No benchmark samples completed."
        val valid = samples.mapNotNull { it.tokensPerSecond.takeIf { speed -> speed.isFinite() && speed >= 0.0 } }
        val average = if (valid.isEmpty()) 0.0 else valid.average()
        val latency = samples.map { it.elapsedMs }.average()
        val passed = samples.count { it.response.isNotBlank() }
        val size = if (modelSizeMb > 0) " · model " + modelSizeMb + " MB" else ""
        val load = loadTimeMs?.let { " · load " + it + " ms" }.orEmpty()
        return "Hindi inference: " + passed + "/" + samples.size + " responses · avg " +
            "%.1f".format(java.util.Locale.ROOT, average) + " tok/s · avg latency " +
            "%.0f".format(java.util.Locale.ROOT, latency) + " ms" + size + load
    }
}
