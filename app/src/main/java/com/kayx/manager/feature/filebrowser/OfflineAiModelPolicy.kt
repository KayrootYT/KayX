package com.kayx.manager.feature.filebrowser

/** Model preflight for 8 GB phones: GGUF file size is not equal to resident RAM. */
internal object OfflineAiModelPolicy {
    const val RECOMMENDED_MODEL = "Qwen3-1.7B Instruct · GGUF Q4_K_M"
    const val RECOMMENDED_MODEL_SIZE = "about 1.2–1.4 GB (varies by quantization build)"
    private const val MIN_FREE_RAM_BYTES = 1_250L * 1024L * 1024L

    /** Mapped GGUF weights are not all eagerly resident; do not add the full file size. */
    fun minimumAvailableRamBytes(modelBytes: Long): Long = MIN_FREE_RAM_BYTES

    fun hasGgufMagic(header: ByteArray): Boolean =
        header.size >= 4 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'G'.code.toByte() &&
            header[2] == 'U'.code.toByte() &&
            header[3] == 'F'.code.toByte()
}
