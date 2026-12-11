package com.kayx.manager.feature.storage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.FolderSearch
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.storage.OfflineStorageInventory
import com.kayx.manager.data.storage.formatBytes
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.glass.glassBackground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

@Composable
fun StorageInventoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val progressCounter = remember { AtomicInteger(0) }
    var progress by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var includeDuplicates by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<OfflineStorageInventory.Result?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var scanJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(scanning) {
        while (scanning) {
            progress = progressCounter.get()
            delay(250)
        }
    }

    fun startScan(resume: Boolean) {
        if (scanning) return
        progressCounter.set(0)
        progress = 0
        message = if (resume) "Resuming saved scan…" else "Scanning shared storage and granted SAF folders…"
        scanning = true
        scanJob = scope.launch {
            try {
                val scanned = withContext(Dispatchers.IO) {
                    OfflineStorageInventory.scan(
                        context = context,
                        includeDuplicates = includeDuplicates,
                        resume = resume,
                        onProgress = { progressCounter.set(it) }
                    )
                }
                result = scanned
                message = when {
                    scanned.truncated -> "Scan reached its safety limit. Results are partial; resume to continue."
                    scanned.checkpointWarning -> "Scan completed, but its resume checkpoint could not be saved."
                    scanned.inaccessibleRoots > 0 -> "Scan completed with inaccessible folders."
                    else -> "Scan completed."
                }
            } catch (cancelled: CancellationException) {
                message = "Scan cancelled. Use Resume to continue from the saved checkpoint."
                throw cancelled
            } catch (failure: Exception) {
                message = "Scan failed: ${failure.message ?: failure.javaClass.simpleName}"
            } finally {
                scanning = false
                progress = progressCounter.get()
                scanJob = null
            }
        }
    }

    Column(
        Modifier.fillMaxSize().glassBackground().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Storage inventory", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
            OutlinedButton(onClick = onBack) { Text("Back") }
        }
        Text(
            "A bounded inventory of readable shared storage and folders you have granted through SAF. This scan is read-only.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = includeDuplicates, onCheckedChange = { includeDuplicates = it }, enabled = !scanning)
                    Column(Modifier.weight(1f)) {
                        Text("Calculate duplicate groups", style = MaterialTheme.typography.titleSmall)
                        Text("Extra hashing work; bounded to a limited candidate set.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { startScan(resume = false) }, enabled = !scanning) {
                        Icon(Icons.Default.Search, contentDescription = null)
                        Text(" Scan")
                    }
                    OutlinedButton(onClick = { startScan(resume = true) }, enabled = !scanning) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Text(" Resume")
                    }
                    if (scanning) {
                        OutlinedButton(onClick = { scanJob?.cancel() }) {
                            Icon(Icons.Default.Cancel, contentDescription = null)
                            Text(" Stop")
                        }
                    }
                }
                if (scanning) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator()
                        Text("$progress entries discovered", style = MaterialTheme.typography.bodySmall)
                    }
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        result?.let { inventory ->
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("${inventory.entries.size} entries · ${formatBytes(inventory.totalBytes)}", style = MaterialTheme.typography.titleMedium)
                    Text("${inventory.largeFiles.size} large · ${inventory.oldFiles.size} old · ${inventory.duplicateCandidates.size} duplicate candidates · ${inventory.duplicateGroups.size} duplicate groups", style = MaterialTheme.typography.bodySmall)
                    Text("${inventory.scannedRoots} roots scanned · ${inventory.inaccessibleRoots} inaccessible", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (inventory.truncated) Text("Partial inventory — resume scan to continue.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
            }
            Text("Largest files", style = MaterialTheme.typography.titleSmall)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(inventory.largeFiles.take(200), key = { it.key }) { entry ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(11.dp)) {
                            Text(entry.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(formatBytes(entry.size) + " · " + entry.path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                    }
                }
            }
        } ?: run {
            Spacer(Modifier.height(4.dp))
            Text("No inventory yet. Start a scan to discover large files and storage usage.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
