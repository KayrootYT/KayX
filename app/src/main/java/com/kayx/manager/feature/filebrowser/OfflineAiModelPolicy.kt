package com.kayx.manager.feature.filebrowser

/** Model preflight tuned conservatively for an 8 GB Android phone. */
internal object OfflineAiModelPolicy {
    const val RECOMMENDED_MODEL = "Qwen3-1.7B Instruct · GGUF Q4_K_M"
    const val RECOMMENDED_MODEL_SIZE = "about 1.2–1.4 GB (varies by quantization build)"
    private const val MIN_FREE_RAM_BYTES = 1_500_000_000L
    private const val EXTRA_RUNTIME_HEADROOM_BYTES = 512L * 1024L * 1024L

    fun minimumAvailableRamBytes(modelBytes: Long): Long =
        maxOf(MIN_FREE_RAM_BYTES, modelBytes.coerceAtLeast(0L) + EXTRA_RUNTIME_HEADROOM_BYTES)

    fun hasGgufMagic(header: ByteArray): Boolean =
        header.size >= 4 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'G'.code.toByte() &&
            header[2] == 'U'.code.toByte() &&
            header[3] == 'F'.code.toByte()
}
