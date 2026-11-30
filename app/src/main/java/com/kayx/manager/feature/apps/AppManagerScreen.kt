package com.kayx.manager.feature.apps

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.kayx.manager.data.apk.ApkBackupRepository
import com.kayx.manager.data.filesystem.ExternalOps
import com.kayx.manager.feature.tools.ToolScaffold
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.theme.Accent
import com.kayx.manager.ui.theme.Fg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class AppRow(
    val label: String, val pkg: String, val version: String, val apk: String, val splits: List<String>,
    val system: Boolean, val size: Long, val updated: Long,
    val versionCode: Long, val targetSdk: Int, val permissions: List<String>
)

private fun loadApps(pm: PackageManager): List<AppRow> = pm.getInstalledApplications(0).map { ai ->
    val pi = runCatching { pm.getPackageInfo(ai.packageName, PackageManager.GET_PERMISSIONS) }.getOrNull()
    val versionCode = if (Build.VERSION.SDK_INT >= 28) pi?.longVersionCode ?: 0L else pi?.versionCode?.toLong() ?: 0L
    AppRow(pm.getApplicationLabel(ai).toString(), ai.packageName, pi?.versionName ?: "?", ai.sourceDir,
        ai.splitSourceDirs?.toList().orEmpty(), (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0,
        (listOf(ai.sourceDir) + ai.splitSourceDirs.orEmpty()).sumOf { File(it).length() }, pi?.lastUpdateTime ?: 0L,
        versionCode, ai.targetSdkVersion, pi?.requestedPermissions?.toList().orEmpty())
}

private fun fmt(b: Long): String {
    if (b < 1024) return "$b B"
    val u = arrayOf("KB", "MB", "GB"); var v = b / 1024.0; var i = 0
    while (v >= 1024 && i < u.lastIndex) { v /= 1024; i++ }
    return "%.1f %s".format(v, u[i])
}

@Composable
private fun AppIcon(pm: PackageManager, pkg: String) {
    val bmp by produceState<ImageBitmap?>(null, pkg) {
        value = withContext(Dispatchers.IO) { runCatching { pm.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap() }.getOrNull() }
    }
    val b = bmp
    if (b != null) Image(b, null, Modifier.size(48.dp)) else Icon(Icons.Default.Android, null, Modifier.size(48.dp), tint = Accent)
}

/** Installed apps: launch, app info, uninstall, extract/backup APK (incl. splits), open in APK inspector. */
@Composable
fun AppManagerScreen(onBack: () -> Unit, onOpenApk: (String) -> Unit) {
    val ctx = LocalContext.current
    val pm = ctx.packageManager
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var apps by remember { mutableStateOf<List<AppRow>?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var q by remember { mutableStateOf("") }
    var filter by remember { mutableIntStateOf(0) }
    var sortBy by remember { mutableIntStateOf(0) }
    var sel by remember { mutableStateOf<AppRow?>(null) }

    LaunchedEffect(reloadKey) {
        apps = null
        loadError = null
        val result = withContext(Dispatchers.IO) { runCatching { loadApps(pm) } }
        apps = result.getOrElse {
            loadError = it.message ?: "Unable to load installed applications"
            emptyList()
        }
    }

    val shown = remember(apps, q, filter, sortBy) {
        apps.orEmpty().filter {
            (filter == 2 || (filter == 1) == it.system) &&
                (q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true))
        }.let { l ->
            when (sortBy) { 1 -> l.sortedByDescending { it.size }; 2 -> l.sortedByDescending { it.updated }; else -> l.sortedBy { it.label.lowercase() } }
        }
    }

    fun extract(a: AppRow) = scope.launch {
        val result = withContext(Dispatchers.IO) {
            ApkBackupRepository.backup(
                appLabel = a.label,
                versionName = a.version,
                apkPaths = listOf(a.apk) + a.splits,
                destinationRoot = File(Environment.getExternalStorageDirectory(), "KayX/apk")
            )
        }
        snack.showSnackbar(result.fold(
            { "Backup saved: ${it.name}" },
            { it.message ?: "APK backup failed" }
        ))
    }

    ToolScaffold("Installed apps", onBack, snack) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("APP LIBRARY", style = MaterialTheme.typography.labelSmall, color = Accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            Text("${shown.size} applications", style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                            Text("Manage, inspect and back up installed apps", style = MaterialTheme.typography.bodySmall, color = Fg.copy(.58f))
                        }
                        Box(Modifier.size(54.dp).background(Accent.copy(.15f), RoundedCornerShape(17.dp)), Alignment.Center) {
                            Icon(Icons.Default.Android, null, tint = Accent, modifier = Modifier.size(32.dp))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f).background(Fg.copy(.055f), RoundedCornerShape(13.dp)).padding(10.dp)) {
                            Text("${apps.orEmpty().count { !it.system }}", style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            Text("User apps", style = MaterialTheme.typography.labelSmall, color = Fg.copy(.58f))
                        }
                        Column(Modifier.weight(1f).background(Fg.copy(.055f), RoundedCornerShape(13.dp)).padding(10.dp)) {
                            Text("${apps.orEmpty().count { it.system }}", style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                            Text("System apps", style = MaterialTheme.typography.labelSmall, color = Fg.copy(.58f))
                        }
                        Column(Modifier.weight(1f).background(Fg.copy(.055f), RoundedCornerShape(13.dp)).padding(10.dp)) {
                            Text(fmt(apps.orEmpty().sumOf { it.size }), style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1)
                            Text("APK storage", style = MaterialTheme.typography.labelSmall, color = Fg.copy(.58f))
                        }
                    }
                }
            }
            OutlinedTextField(
                value = q, onValueChange = { q = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                singleLine = true, shape = RoundedCornerShape(16.dp),
                placeholder = { Text("Search apps or package name") },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Accent) },
                trailingIcon = { IconButton(onClick = { reloadKey++ }) { Icon(Icons.Default.Refresh, "Refresh apps") } }
            )
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                listOf("User", "System", "All").forEachIndexed { i, l -> FilterChip(filter == i, { filter = i }, { Text(l, maxLines = 1, softWrap = false) }) }
                Spacer(Modifier.width(6.dp))
                listOf("A–Z", "Size", "Date").forEachIndexed { i, l -> FilterChip(sortBy == i, { sortBy = i }, { Text(l, maxLines = 1, softWrap = false) }) }
            }
            if (apps == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
            else if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize(), Alignment.Center) {
                    Text(loadError ?: if (q.isBlank()) "No installed applications found" else "No apps match your search", color = Fg.copy(.65f))
                }
            } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(shown, key = { it.pkg }) { a ->
                    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), onClick = { sel = a }) {
                        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(58.dp).background(Accent.copy(.09f), RoundedCornerShape(17.dp)), Alignment.Center) {
                                AppIcon(pm, a.pkg)
                            }
                            Spacer(Modifier.width(13.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                Text(a.pkg, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = Fg.copy(.52f))
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Text("v${a.version}", style = MaterialTheme.typography.labelSmall, color = Accent)
                                    Text("•", color = Fg.copy(.35f))
                                    Text(fmt(a.size), style = MaterialTheme.typography.labelSmall, color = Fg.copy(.6f))
                                    if (a.splits.isNotEmpty()) Text("SPLIT", style = MaterialTheme.typography.labelSmall, color = Accent)
                                }
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = Fg.copy(.48f))
                        }
                    }
                }
            }
        }
    }

    sel?.let { a ->
        val acts = listOf<Pair<String, () -> Unit>>(
            "Launch" to { pm.getLaunchIntentForPackage(a.pkg)?.let { ctx.startActivity(it) } ?: Toast.makeText(ctx, "No launcher activity", Toast.LENGTH_SHORT).show() },
            "App info (system)" to { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}"))) },
            "Inspect APK" to { onOpenApk(a.apk) },
            "Extract / backup APK" to { extract(a) },
            "Copy package name" to { ExternalOps.copyText(ctx, a.pkg) },
            "Uninstall" to { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}"))) }
        )
        AlertDialog({ sel = null }, title = { Text(a.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Package: ${a.pkg}", style = MaterialTheme.typography.bodySmall)
                Text("Version: ${a.version} (${a.versionCode})", style = MaterialTheme.typography.bodySmall)
                Text("Target SDK: ${a.targetSdk} · APK size: ${fmt(a.size)}", style = MaterialTheme.typography.bodySmall)
                Text("Installed APK parts: ${1 + a.splits.size}", style = MaterialTheme.typography.bodySmall)
                Text("${a.permissions.size} requested permission(s)", style = MaterialTheme.typography.bodySmall)
                a.permissions.forEach { permission -> Text("• $permission", style = MaterialTheme.typography.labelSmall, color = Fg.copy(.65f)) }
                Spacer(Modifier.height(8.dp))
                acts.forEach { (l, r) -> TextButton({ sel = null; runCatching { r() } }, Modifier.fillMaxWidth()) { Text(l) } }
            } },
            confirmButton = {}, dismissButton = { TextButton({ sel = null }) { Text("Close") } })
    }
}
