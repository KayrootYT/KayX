package com.kayx.manager.data.storage

import dev.ffmpegkit.llama.Llama
import dev.ffmpegkit.llama.LlamaModel

/**
 * Adapter for llama-android's local llama.cpp embedding API.
 * Use a GGUF model that supports embedding output; do not assume every chat-tuned model
 * is retrieval-trained. The caller owns model lifecycle and must serialize access to it.
 */
class LlamaOfflineEmbeddingProvider(
    private val model: LlamaModel,
    override val providerId: String
) : OfflineEmbeddingProvider {
    init { require(providerId.isNotBlank() && providerId.length <= 160) }

    override suspend fun embed(text: String): FloatArray {
        require(text.isNotBlank() && text.length <= 120_000)
        return Llama.embed(model, text).also { vector ->
            require(vector.isNotEmpty() && vector.size <= 4096 && vector.all { it.isFinite() }) {
                "The local embedding model returned an invalid vector."
            }
        }
    }
}
