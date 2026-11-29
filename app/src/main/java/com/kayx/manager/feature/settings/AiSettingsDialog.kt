package com.kayx.manager.feature.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.ai.AiCredentialVault
import com.kayx.manager.data.ai.AiMemoryStore
import com.kayx.manager.data.ai.AiProviderConfig
import com.kayx.manager.data.ai.AiSettingsStore

@Composable
fun AiSettingsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val vault = remember(context) { AiCredentialVault(context) }
    val memory = remember(context) { AiMemoryStore(context) }
    val initial = remember(context) { AiSettingsStore.load(context) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var endpoint by remember { mutableStateOf(initial.baseUrl) }
    var model by remember { mutableStateOf(initial.model) }
    var apiKey by remember { mutableStateOf("") }
    var keyConfigured by remember { mutableStateOf(vault.hasApiKey()) }
    var memoryEnabled by remember { mutableStateOf(memory.isEnabled()) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("KayX AI") }, text = {
        Column(Modifier.fillMaxWidth().widthIn(max = 520.dp)) {
            Text("AI is optional. Local file management continues to work without an account or internet.", style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(endpoint, { endpoint = it; error = null }, Modifier.fillMaxWidth(), label = { Text("HTTPS API base URL") },
                placeholder = { Text("https://provider.example/v1") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(model, { model = it; error = null }, Modifier.fillMaxWidth(), label = { Text("Model name") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(apiKey, { apiKey = it; error = null }, Modifier.fillMaxWidth(),
                label = { Text(if (keyConfigured) "Replace API key (leave blank to keep)" else "API key") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            if (keyConfigured) TextButton(onClick = { vault.clearApiKey(); keyConfigured = false; apiKey = ""; enabled = false }) { Text("Remove saved API key") }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Switch(checked = enabled, onCheckedChange = { enabled = it; error = null }); Spacer(Modifier.width(8.dp)); Text("Enable optional AI requests")
            }
            Spacer(Modifier.height(8.dp))
            Text("Private memory", style = MaterialTheme.typography.titleSmall)
            Text("OFF by default. KayX never saves chats or files automatically. Only information explicitly saved by an AI feature can be retained.", style = MaterialTheme.typography.bodySmall)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Switch(checked = memoryEnabled, onCheckedChange = { memory.setEnabled(it); memoryEnabled = it })
                Spacer(Modifier.width(8.dp)); Text(if (memoryEnabled) "Opt-in memory enabled" else "Opt-in memory disabled")
            }
            if (memoryEnabled) TextButton(onClick = { memory.clear() }) { Text("Delete all saved AI memories") }
            error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    }, confirmButton = {
        Button(onClick = {
            when (val validation = AiProviderConfig(endpoint, model, enabled).validate()) {
                is AiProviderConfig.Validation.Invalid -> error = validation.reason
                AiProviderConfig.Validation.Valid -> runCatching {
                    if (apiKey.isNotBlank()) vault.saveApiKey(apiKey)
                    check(!enabled || vault.hasApiKey()) { "Add an API key before enabling AI" }
                    AiSettingsStore.save(context, AiProviderConfig(endpoint, model, enabled))
                }.onSuccess { onDismiss() }.onFailure { error = it.message ?: "Could not save AI settings" }
            }
        }) { Text("Save") }
    }, dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } })
}
