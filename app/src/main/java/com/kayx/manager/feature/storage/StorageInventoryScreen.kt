package com.kayx.manager.feature.storage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.storage.OfflineStorageInventory
import com.kayx.manager.data.storage.formatBytes
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.ios.KayXMetricTile
import com.kayx.manager.ui.ios.KayXPageHeader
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
        KayXPageHeader(
            title = "Storage inventory",
            eyebrow = "DEVICE INTELLIGENCE",
            subtitle = "A read-only, bounded view of shared storage and folders granted through SAF",
            leading = {
                androidx.compose.material3.IconButton(onClick = onBack) {
                    androidx.compose.material3.Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                }
            },
            actions = {
                com.kayx.manager.ui.Icon3D(Icons.Default.Storage, MaterialTheme.colorScheme.primary,
                    size = 44.dp, contentDescription = "Storage inventory")
            }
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
                        Text("Scan")
                    }
                    OutlinedButton(onClick = { startScan(resume = true) }, enabled = !scanning) {
                        Text("Resume")
                    }
                    if (scanning) {
                        OutlinedButton(onClick = { scanJob?.cancel() }) {
                            Text("Stop")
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KayXMetricTile(
                        label = "Entries",
                        value = inventory.entries.size.toString(),
                        icon = Icons.Default.Folder,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                        detail = formatBytes(inventory.totalBytes)
                    )
                    KayXMetricTile(
                        label = "Large files",
                        value = inventory.largeFiles.size.toString(),
                        icon = Icons.Default.Storage,
                        tint = Color(0xFFE29A47),
                        modifier = Modifier.weight(1f)
                    )
                    KayXMetricTile(
                        label = "Duplicate groups",
                        value = inventory.duplicateGroups.size.toString(),
                        icon = Icons.Default.ContentCopy,
                        tint = Color(0xFF8A82E8),
                        modifier = Modifier.weight(1f)
                    )
                }
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        com.kayx.manager.ui.Icon3D(Icons.Default.WarningAmber, MaterialTheme.colorScheme.primary,
                            size = 30.dp, contentDescription = "Scan coverage")
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${inventory.scannedRoots} roots scanned · ${inventory.inaccessibleRoots} inaccessible",
                                style = MaterialTheme.typography.labelMedium)
                            if (inventory.truncated) Text("Partial inventory — resume scan to continue.",
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
            Text("Largest files", style = MaterialTheme.typography.titleSmall)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(inventory.largeFiles.take(200), key = { it.key }) { entry ->
                    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            com.kayx.manager.ui.Icon3D(Icons.Default.Storage, MaterialTheme.colorScheme.primary,
                                size = 34.dp, contentDescription = "Large file")
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(entry.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                                Text(formatBytes(entry.size) + " · " + entry.path, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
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
