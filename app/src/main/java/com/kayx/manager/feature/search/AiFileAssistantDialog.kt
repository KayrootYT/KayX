package com.kayx.manager.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.kayx.manager.data.ai.OfflineFileCommandEngine
import com.kayx.manager.domain.model.FileItem
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.ai.AiAgentOrchestrator
import com.kayx.manager.data.ai.AiAgentPlan
import com.kayx.manager.data.ai.AiChatClient
import com.kayx.manager.data.ai.AiChatMessage
import com.kayx.manager.data.ai.AiChatResult
import com.kayx.manager.data.ai.AiFileTools
import com.kayx.manager.data.ai.AiSettingsStore
import com.kayx.manager.data.ai.AiToolPermissionGate
import com.kayx.manager.data.ai.AiToolRegistry
import com.kayx.manager.data.ai.OpenAiCompatibleChatClient
import com.kayx.manager.data.filesystem.StorageLocation
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun AiFileAssistantDialog(root: File, onDismiss: () -> Unit, onOpenFile: (FileItem) -> Unit, onOpenDirectory: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val offlineEngine = remember { OfflineFileCommandEngine() }
    val fileTools = remember(context, root) {
        AiFileTools(context.applicationContext, currentLocation = { StorageLocation.Local(root) })
    }
    var prompt by remember { mutableStateOf("") }
    var allowRead by remember { mutableStateOf(false) }
    var offlineMode by remember { mutableStateOf(true) }
    var resultEntries by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var response by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("KayX File Assistant") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.heightIn(max = 440.dp)) {
                Text(
                    "Ask about files in shared internal storage. The AI provider receives your question and tool definitions; file listing/search runs on-device. No file contents or arbitrary paths are sent.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it; response = null },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Text command") },
                    placeholder = { Text("List files here / search for invoices") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy
                )
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Offline commands", style = MaterialTheme.typography.titleSmall)
                        Text("Runs locally; no account, API or internet.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = offlineMode, onCheckedChange = { offlineMode = it }, enabled = !busy)
                }
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Allow read-only file access", style = MaterialTheme.typography.titleSmall)
                        Text("Required; no changes or deletion are possible.", style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(checked = allowRead, onCheckedChange = { allowRead = it }, enabled = !busy)
                }
                response?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Column {
                    for (item in resultEntries.take(20)) {
                        TextButton(onClick = {
                            if (item.isDir) onOpenDirectory(item.path) else onOpenFile(item)
                            onDismiss()
                        }, enabled = !busy) {
                            Text(if (item.isDir) "Folder: ${item.name}" else "File: ${item.name}")
                        }
                    }
                }
                if (error && response == null) Text("Request could not be completed.", color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && prompt.isNotBlank() && allowRead,
                onClick = {
                    busy = true
                    response = null
                    resultEntries = emptyList()
                    error = false
                    scope.launch {
                        try {
                            if (offlineMode) {
                                val result = offlineEngine.execute(prompt, root)
                                response = result.message
                                resultEntries = result.entries
                                result.openTarget?.let(onOpenFile)
                                return@launch
                            }
                            val config = AiSettingsStore.load(context)
                            val client: AiChatClient = OpenAiCompatibleChatClient(context, config)
                            val toolRegistry = AiToolRegistry(
                                tools = fileTools.registeredTools(),
                                permissionGate = AiToolPermissionGate { permission ->
                                    permission == AiFileTools.FILE_READ_PERMISSION && allowRead
                                },
                                confirmation = { _, _ -> false }
                            )
                            when (val result = (client as? com.kayx.manager.data.ai.AiToolChatClient
                                ?: throw IllegalStateException("Configured AI client does not support tool calling"))
                                .completeWithTools(
                                    listOf(AiChatMessage(
                                        AiChatMessage.Role.USER,
                                        "You are KayX's read-only file assistant. Use the available file tools to answer the user's request. Never claim a tool ran unless it is returned. User request: ${prompt.trim().take(2000)}"
                                    )),
                                    toolRegistry.definitions()
                                )) {
                                is AiChatResult.Success -> response = result.text
                                is AiChatResult.Failure -> { response = result.reason; error = true }
                                is AiChatResult.ToolCalls -> {
                                    val report = AiAgentOrchestrator(toolRegistry).execute(
                                        AiAgentPlan("file-assistant-${System.currentTimeMillis()}", result.calls)
                                    )
                                    response = report.steps.joinToString("\n\n") { step ->
                                        "${step.toolName}: " + when (val toolResult = step.result) {
                                            is com.kayx.manager.data.ai.AiToolResult.Success -> toolResult.value
                                            is com.kayx.manager.data.ai.AiToolResult.Rejected -> "Rejected: ${toolResult.reason}"
                                            com.kayx.manager.data.ai.AiToolResult.PermissionDenied -> "Permission denied"
                                            com.kayx.manager.data.ai.AiToolResult.ConfirmationRequired -> "Confirmation required"
                                            com.kayx.manager.data.ai.AiToolResult.TimedOut -> "Timed out"
                                            com.kayx.manager.data.ai.AiToolResult.Failed -> "Failed"
                                        }
                                    }.ifBlank { "The assistant did not request a file operation." }
                                    if (!report.completed) error = true
                                }
                            }
                        } catch (failure: Exception) {
                            response = failure.message?.take(240) ?: "Could not complete the request."
                            error = true
                        } finally {
                            busy = false
                        }
                    }
                }
            ) { Text(if (busy) "Working…" else if (offlineMode) "Run offline" else "Ask AI") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("Close") }
        }
    )
}
