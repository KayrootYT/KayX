package com.kayx.manager.feature.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.ai.OfflineFileCommandEngine
import com.kayx.manager.domain.model.FileItem
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun AiFileAssistantDialog(
    root: File,
    onDismiss: () -> Unit,
    onOpenFile: (FileItem) -> Unit,
    onOpenDirectory: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val engine = remember { OfflineFileCommandEngine() }
    var command by remember { mutableStateOf("") }
    var response by remember { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("KayX Offline File Assistant") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Commands run locally on this device. No account, API, internet, file upload, or file modification is used.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = command,
                    onValueChange = {
                        command = it
                        response = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Text command") },
                    placeholder = { Text("list files / search invoice / find images") },
                    minLines = 2,
                    maxLines = 4,
                    enabled = !busy
                )
                response?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    entries.take(20).forEach { item ->
                        TextButton(
                            onClick = {
                                if (item.isDir) onOpenDirectory(item.path) else onOpenFile(item)
                                onDismiss()
                            },
                            enabled = !busy
                        ) {
                            Text(if (item.isDir) "Folder: ${item.name}" else "File: ${item.name}")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = command.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    response = null
                    entries = emptyList()
                    scope.launch {
                        try {
                            val result = engine.execute(command, root)
                            response = result.message
                            entries = result.entries
                            result.openTarget?.let(onOpenFile)
                            if (result.openTarget != null) onDismiss()
                        } catch (failure: Exception) {
                            response = failure.message?.take(240)
                                ?: "The offline command could not be completed."
                        } finally {
                            busy = false
                        }
                    }
                }
            ) {
                Text(if (busy) "Working…" else "Run offline")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text("Close")
            }
        }
    )
}
