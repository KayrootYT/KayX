package com.kayx.manager.feature.filebrowser

/** Validates model-proposed actions against KayX's deterministic allow-listed command grammar. */
internal fun parseOfflineAiActionSuggestion(response: String): OfflineAssistantCommand? {
    if (response.length > 2_048) return null
    val commandLine = response.lineSequence().firstOrNull {
        it.trimStart().startsWith("KAYX_COMMAND:", ignoreCase = true)
    } ?: return null
    val commandText = commandLine.substringAfter(':').trim()
    if (commandText.isBlank() || commandText.length > 512) return null
    return OfflineAssistantParser.parse(commandText)
}
