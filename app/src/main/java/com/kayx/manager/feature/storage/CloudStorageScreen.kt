package com.kayx.manager.feature.storage

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.filesystem.SafRepository
import com.kayx.manager.ui.glass.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CLOUD_PREFS = "kayx_cloud_storage"
private const val CLOUD_TREES = "connected_tree_uris"

private fun cloudTreeUris(context: Context): Set<String> = context.getSharedPreferences(CLOUD_PREFS, Context.MODE_PRIVATE)
    .getStringSet(CLOUD_TREES, emptySet()).orEmpty()

private fun saveCloudTreeUris(context: Context, uris: Set<String>) {
    context.getSharedPreferences(CLOUD_PREFS, Context.MODE_PRIVATE).edit().putStringSet(CLOUD_TREES, uris).apply()
}

private data class CloudLocation(val uri: Uri, val name: String, val provider: String, val writable: Boolean)

private fun cloudProviderLabel(context: Context, uri: Uri): String {
    val authority = uri.authority ?: return "Document provider"
    val providerInfo = runCatching { context.packageManager.resolveContentProvider(authority, 0) }.getOrNull()
    val appInfo = providerInfo?.applicationInfo
    return appInfo?.let { runCatching { context.packageManager.getApplicationLabel(it).toString() }.getOrNull() }
        ?.takeIf { it.isNotBlank() } ?: authority
}

/** Uses Android document providers; authentication remains inside the provider's official app. */
@Composable
fun CloudStorageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var locations by remember { mutableStateOf<List<CloudLocation>>(emptyList()) }
    var selected by remember { mutableStateOf<Uri?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        loading = true
        locations = withContext(Dispatchers.IO) {
            val granted = SafRepository.persistedTrees(context).map { it.toString() }.toSet()
            val connected = cloudTreeUris(context).filter { it in granted }
            val resolved = connected.mapNotNull { rawUri ->
                val uri = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return@mapNotNull null
                runCatching {
                    val root = SafRepository.tree(context, uri) ?: return@runCatching null
                    CloudLocation(uri, root.name?.takeIf { it.isNotBlank() } ?: "Connected storage",
                        cloudProviderLabel(context, uri), SafRepository.hasWriteAccess(context, uri))
                }.getOrNull()
            }
            saveCloudTreeUris(context, resolved.map { it.uri.toString() }.toSet())
            resolved
        }
        loading = false
    }

    val connectPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            if (SafRepository.persistTreePermission(context, uri)) {
                message = "Storage provider connected"
                scope.launch { refresh() }
            } else message = "Could not save access. Select a provider that grants persistent read permission."
        }
    }

    LaunchedEffect(Unit) { refresh() }
    BackHandler(selected != null) { selected = null }

    if (selected != null) {
        SafBrowserScreen(treeUri = selected!!, onBack = { selected = null })
        return
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Text("Cloud storage", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = { connectPicker.launch(null) }) { Icon(Icons.Default.Add, contentDescription = "Connect cloud storage") }
        }
        Text(
            "Connect a cloud account or remote document provider available on this device. Sign-in and provider security are handled by its official Android app.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        GlassCard(Modifier.fillMaxWidth().clickable { connectPicker.launch(null) }) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Connect storage provider", style = MaterialTheme.typography.titleMedium)
                    Text("Google Drive, Dropbox, OneDrive, Nextcloud and other providers when exposed by Android",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Default.Add, contentDescription = null)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Connected locations", style = MaterialTheme.typography.titleMedium)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (locations.isEmpty() && !loading) {
            Text("No cloud or remote locations connected yet.", modifier = Modifier.padding(vertical = 20.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(locations, key = { it.uri.toString() }) { item ->
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f).clickable { selected = item.uri }) {
                            Text(item.name, style = MaterialTheme.typography.titleSmall)
                            Text(item.provider, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (item.writable) "Read and write access" else "Read-only access",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { selected = item.uri }) { Text("Open") }
                        IconButton(onClick = {
                            SafRepository.removeTree(context, item.uri)
                            locations = locations.filterNot { it.uri == item.uri }
                            message = "Disconnected from KayX. Your cloud files were not deleted."
                        }) { Icon(Icons.Default.LinkOff, contentDescription = "Disconnect ${item.provider}") }
                    }
                }
            }
        }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
        Spacer(Modifier.height(8.dp))
        Text(
            "Availability depends on the provider app exposing folders through Android's document picker. This first integration browses and transfers provider files; continuous background sync and direct provider-specific OAuth APIs are not included.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
