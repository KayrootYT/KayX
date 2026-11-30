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


/** Human-readable confirmation preview; implementation syntax is never shown to the user. */
internal fun offlineAssistantActionSummary(command: OfflineAssistantCommand): String = when (command) {
    is OfflineAssistantCommand.OpenItem -> "मैं \${command.name} खोलने जा रहा हूँ।"
    is OfflineAssistantCommand.OpenFolder -> "मैं \${command.name} फ़ोल्डर खोलने जा रहा हूँ।"
    is OfflineAssistantCommand.TransferItem -> if (command.move)
        "मैं \${command.name} को \${command.destinationName} में ले जाने की तैयारी कर रहा हूँ।"
    else "मैं \${command.name} की कॉपी \${command.destinationName} में बनाने की तैयारी कर रहा हूँ।"
    is OfflineAssistantCommand.TransferSelected -> if (command.move)
        "मैं चुनी हुई फ़ाइलों को \${command.destinationName} में ले जाने की तैयारी कर रहा हूँ।"
    else "मैं चुनी हुई फ़ाइलों की कॉपी \${command.destinationName} में बनाने की तैयारी कर रहा हूँ।"
    is OfflineAssistantCommand.RenameItem -> "मैं \${command.currentName} का नाम \${command.newName} करने की तैयारी कर रहा हूँ।"
    is OfflineAssistantCommand.DeleteItem -> "मैं \${command.name} को हटाने की तैयारी कर रहा हूँ।"
    OfflineAssistantCommand.DeleteSelected -> "मैं चुनी हुई फ़ाइलों को हटाने की तैयारी कर रहा हूँ।"
    else -> "मैंने आपका अनुरोध समझ लिया है। अगली स्क्रीन पर कार्रवाई की पुष्टि करें।"
}

/** Remove the private action bridge line before rendering model prose in the chat. */
internal fun offlineAssistantUserFacingText(response: String): String =
    response.lineSequence()
        .filterNot { it.trimStart().startsWith("KAYX_COMMAND:", ignoreCase = true) }
        .joinToString("\n")
        .trim()
