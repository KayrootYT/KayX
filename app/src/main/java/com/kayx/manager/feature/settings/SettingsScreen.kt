package com.kayx.manager.feature.settings

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import android.net.Uri
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayx.manager.data.advanced.AdvancedAccessRepository
import com.kayx.manager.data.advanced.ShizukuShell
import com.kayx.manager.data.settings.BgStyle
import com.kayx.manager.data.settings.PrivilegedBackend
import com.kayx.manager.data.settings.AccentChoice
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.data.settings.SettingsBackup
import com.kayx.manager.data.settings.ThemeMode
import com.kayx.manager.data.filesystem.SafRepository
import com.kayx.manager.domain.model.SearchMode
import com.kayx.manager.domain.model.SortBy
import com.kayx.manager.ui.glass.glassBackground
import com.kayx.manager.ui.ios.*
import com.kayx.manager.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Blue = Color(0xFF007AFF)
private val Green = Color(0xFF34C759)
private val Orange = Color(0xFFFF9500)
private val Red = Color(0xFFFF3B30)
private val Gray = Color(0xFF8E8E93)
private val Purple = Color(0xFFAF52DE)
private val Teal = Color(0xFF30B0C7)

@Composable
fun SettingsScreen(storageGranted: Boolean, onManageStorage: () -> Unit, onBack: () -> Unit, showBack: Boolean = true, onOpenSaf: (Uri) -> Unit = {}, onOpenGlassStudio: () -> Unit = {}) {
    BackHandler(onBack = onBack)
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var rootStatus by remember { mutableStateOf<String?>(null) }
    var checkingRoot by remember { mutableStateOf(false) }
    var shizukuState by remember { mutableStateOf(runCatching { ShizukuShell.state(ctx) }.getOrDefault(ShizukuShell.State.NOT_RUNNING)) }
    var safTrees by remember { mutableStateOf(SafRepository.persistedTrees(ctx)) }
    val safCount = safTrees.size
    val safPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            SafRepository.persistTreePermission(ctx, uri)
            safTrees = SafRepository.persistedTrees(ctx)
        }
    }
    var pendingSettingsImport by remember { mutableStateOf<Uri?>(null) }
    var confirmSettingsImport by remember { mutableStateOf(false) }
    val exportSettingsPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    val json = SettingsBackup.export(ctx)
                    ctx.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(json) }
                        ?: error("Cannot write settings backup")
                }
            }
            Toast.makeText(ctx, if (result.isSuccess) "Settings backup exported" else "Export failed: ${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
        }
    }
    val importSettingsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingSettingsImport = uri
            confirmSettingsImport = true
        }
    }
    DisposableEffect(Unit) {
        val remove = ShizukuShell.addStateListener { shizukuState = runCatching { ShizukuShell.state(ctx) }.getOrDefault(ShizukuShell.State.NOT_RUNNING) }
        onDispose { remove() }
    }
    var showLicenses by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val appInfo = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull() }
    val versionName = appInfo?.versionName ?: "—"
    val versionCode = appInfo?.versionCode?.toString() ?: "—"

    Column(Modifier.fillMaxSize().glassBackground().statusBarsPadding()) {
        // iOS-style back button (hidden when Settings is a bottom-bar tab)
        if (showBack) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onBack).padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.ChevronLeft, null, tint = p.accent, modifier = Modifier.size(30.dp))
                Text("Back", color = p.accent, fontSize = 17.sp)
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            IosLargeTitle("Settings")

            // ---------------- Appearance ----------------
            IosSection("Appearance", "AMOLED uses a pure black background — saves battery on OLED screens.") {
                val modes = ThemeMode.values()
                IosSegmentedRow("Appearance mode", modes.map { it.label }, modes.indexOf(SettingsStore.themeMode)) { SettingsStore.updateThemeMode(modes[it]) }
                IosDivider()
                KayXThemeStudio()
                IosDivider()
                IosRow(
                    "Liquid Glass Studio", icon = Icons.Default.WaterDrop, iconBg = Blue, chevron = true,
                    subtitle = "IOR, dispersion, ripples, backgrounds, custom image, shapes and material controls.",
                    onClick = onOpenGlassStudio
                )
                IosDivider()
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("Accent colour", fontSize = 17.sp, color = p.fg)
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        AccentChoice.values().forEach { c ->
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(if (p.dark) c.dark else c.light)
                                    .clickable { SettingsStore.updateAccent(c) },
                                Alignment.Center
                            ) {
                                if (c == SettingsStore.accent) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
                IosDivider()
                val styles = BgStyle.values()
                IosSegmentedRow("Background", styles.map { it.label }, styles.indexOf(SettingsStore.bgStyle),
                    subtitle = "Glow is static. Aurora, Orbs and Cubes are animated 3D themes (Orbs/Cubes use a bit more battery).") {
                    SettingsStore.updateBgStyle(styles[it])
                }
                IosDivider()
                IosSwitchRow("3D icons", SettingsStore.icons3d, SettingsStore::updateIcons3d,
                    icon = Icons.Default.ViewInAr, iconBg = Purple, subtitle = "Glossy dimensional icons with a subtle flip on selection. Folders always keep the folder shape.")
            }

            // ---------------- File manager ----------------
            IosSection("File manager", "Defaults apply when you open the browser. You can still change them from the ⋮ menu.") {
                IosSwitchRow("Show hidden files", SettingsStore.showHidden, SettingsStore::updateShowHidden, Icons.Default.VisibilityOff, Gray)
                IosDivider(58.dp)
                IosSwitchRow("Dual pane by default", SettingsStore.dualPane, SettingsStore::updateDualPane, Icons.Default.ViewColumn, Blue)
                IosDivider(58.dp)
                IosSwitchRow("Dual pane: swipe tabs (full screen)", SettingsStore.dualTabs, SettingsStore::updateDualTabs, Icons.Default.ViewColumn, Blue)
                IosDivider(58.dp)
                IosSwitchRow("Confirm before delete", SettingsStore.confirmDelete, SettingsStore::updateConfirmDelete, Icons.Default.Delete, Red)
                IosDivider(58.dp)
                IosSwitchRow("File operation sounds", SettingsStore.operationSounds, SettingsStore::updateOperationSounds,
                    Icons.Default.VolumeUp, Purple, subtitle = "Different subtle sounds for copy, move, delete, rename and extract.")
                IosDivider()
                val sorts = SortBy.values()
                IosSegmentedRow("Default sort", sorts.map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } }, sorts.indexOf(SettingsStore.defaultSort)) {
                    SettingsStore.updateDefaultSort(sorts[it])
                }
            }

            // ---------------- Search ----------------
            IosSection("File search", "Regex is case-insensitive. Filename search checks all nested folders and reuses a short-lived index for faster repeat searches.") {
                val modes = SearchMode.values()
                IosSegmentedRow("Filename matching", modes.map { it.label }, modes.indexOf(SettingsStore.searchMode)) { SettingsStore.updateSearchMode(modes[it]) }
                IosDivider()
                val day = 86_400_000L
                val ages = listOf(0L, day, 7 * day, 30 * day)
                IosSegmentedRow("Modified within", listOf("Any", "24 h", "7 days", "30 days"), ages.indexOf(SettingsStore.searchAgeMs).coerceAtLeast(0)) { SettingsStore.updateSearchAge(ages[it]) }
            }

            // ---------------- Bookmarks ----------------
            IosSection("Bookmarks", "Add bookmarks from the browser's ⋮ menu. Long-press one on Home to remove it.") {
                IosRow("Saved bookmarks", icon = Icons.Default.Bookmark, iconBg = Orange) {
                    Text("${SettingsStore.bookmarks.size}", fontSize = 17.sp, color = p.muted)
                }
                IosDivider()
                IosSegmentedRow("Add new bookmarks at", listOf("Bottom", "Top"), if (SettingsStore.bookmarksOnTop) 1 else 0) { SettingsStore.updateBookmarksOnTop(it == 1) }
            }

            // ---------------- Settings backup ----------------
            IosSection("Settings backup", "Export and restore appearance and tool preferences. File paths, SAF grants, credentials and private data are never included.") {
                IosRow("Export settings", icon = Icons.Default.FileUpload, iconBg = Blue, chevron = true,
                    onClick = { exportSettingsPicker.launch("KayX-settings.json") })
                IosDivider(58.dp)
                IosRow("Import settings", icon = Icons.Default.FileDownload, iconBg = Teal, chevron = true,
                    onClick = { importSettingsPicker.launch(arrayOf("application/json", "text/*")) })
            }

            // ---------------- Text editor ----------------
            IosSection("Text editor", "Backup copies are saved next to the file as name.ext.bak.") {
                IosRow("Font size", icon = Icons.Default.FormatSize, iconBg = Orange, subtitle = "${SettingsStore.editorFontSize} sp") {
                    IosStepper(SettingsStore.editorFontSize, SettingsStore::updateEditorFontSize, 10..24)
                }
                IosDivider(58.dp)
                IosSwitchRow("Syntax highlighting", SettingsStore.syntaxHighlight, SettingsStore::updateSyntaxHighlight, Icons.Default.Code, Blue, subtitle = "XML, HTML, JSON, Smali, code (files up to 200 KB)")
                IosDivider(58.dp)
                IosSwitchRow("Create .bak on save", SettingsStore.editorBackup, SettingsStore::updateEditorBackup, Icons.Default.Save, Green)
            }

            // ---------------- Hex viewer ----------------
            IosSection("Hex editor") {
                val opts = listOf(4, 8, 12)
                IosSegmentedRow("Bytes per row", opts.map { "$it" }, opts.indexOf(SettingsStore.hexBytesPerRow).coerceAtLeast(0)) {
                    SettingsStore.updateHexBytes(opts[it])
                }
            }

            // ---------------- Image viewer ----------------
            IosSection("Image viewer") {
                val opts = listOf(4f, 8f, 16f)
                IosSegmentedRow("Maximum zoom", opts.map { "${it.toInt()}×" }, opts.indexOf(SettingsStore.maxZoom).coerceAtLeast(1)) {
                    SettingsStore.updateMaxZoom(opts[it])
                }
            }

            // ---------------- HTML preview ----------------
            IosSection("HTML preview", "Opens .html files in a built-in viewer. Local files only; no network access is added.") {
                IosSwitchRow("Enable JavaScript", SettingsStore.htmlJavaScript, SettingsStore::updateHtmlJavaScript, Icons.Default.Language, Teal)
            }

            // ---------------- Storage ----------------
            IosSection("Storage access") {
                IosRow(
                    "All files access", icon = Icons.Default.Storage, iconBg = Blue, chevron = true, onClick = onManageStorage,
                    subtitle = if (storageGranted) "Granted" else "Not granted — tap to allow"
                )
                IosRow(
                    "Add SD card / SAF folder",
                    icon = Icons.Default.CreateNewFolder,
                    iconBg = Teal,
                    chevron = true,
                    subtitle = if (safCount == 0) "Choose a document tree" else "$safCount persistent folder(s)",
                    onClick = { safPicker.launch(null) }
                )
                safTrees.forEachIndexed { index, treeUri ->
                    IosDivider(58.dp)
                    IosRow(
                        "Open SD card folder ${index + 1}",
                        icon = Icons.Default.FolderOpen,
                        iconBg = Teal,
                        chevron = true,
                        subtitle = treeUri.lastPathSegment?.substringAfter(':')?.replace("/", " / ") ?: treeUri.authority.orEmpty(),
                        onClick = { onOpenSaf(treeUri) }
                    )
                    IosDivider(58.dp)
                    IosRow(
                        "Remove access",
                        icon = Icons.Default.LinkOff,
                        iconBg = Red,
                        chevron = true,
                        subtitle = "Revoke this saved folder permission",
                        onClick = {
                            SafRepository.removeTree(ctx, treeUri)
                            safTrees = SafRepository.persistedTrees(ctx)
                        }
                    )
                }
            }

            // ---------------- Advanced access ----------------
            IosSection("Advanced access", "Checking root may show a permission prompt from your root manager. Shizuku shows its own permission dialog.") {
                IosRow(
                    "Root access", icon = Icons.Default.Security, iconBg = Gray,
                    subtitle = rootStatus ?: "Tap to check",
                    onClick = {
                        if (!checkingRoot) {
                            checkingRoot = true
                            scope.launch {
                                val s = AdvancedAccessRepository().checkAccessStatus()
                                rootStatus = when {
                                    s.rootGranted -> "Granted"
                                    s.rootAvailable -> "su found, permission denied"
                                    else -> "Not available"
                                }
                                checkingRoot = false
                            }
                        }
                    }
                ) { if (checkingRoot) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = p.accent) }
                IosDivider(58.dp)
                IosRow(
                    "Shizuku", icon = Icons.Default.Bolt, iconBg = Teal, subtitle = shizukuState.label,
                    onClick = {
                        when (shizukuState) {
                            ShizukuShell.State.NOT_INSTALLED, ShizukuShell.State.NOT_RUNNING, ShizukuShell.State.OUTDATED -> ShizukuShell.openShizuku(ctx)
                            ShizukuShell.State.NEEDS_PERMISSION, ShizukuShell.State.DENIED -> ShizukuShell.requestPermission {
                                shizukuState = runCatching { ShizukuShell.state(ctx) }.getOrDefault(ShizukuShell.State.NOT_RUNNING)
                            }
                            ShizukuShell.State.READY -> shizukuState = ShizukuShell.state(ctx)
                        }
                    }
                ) {
                    Text(
                        when (shizukuState) {
                            ShizukuShell.State.READY -> "On"
                            ShizukuShell.State.NEEDS_PERMISSION, ShizukuShell.State.DENIED -> "Allow"
                            ShizukuShell.State.NOT_INSTALLED -> "Get"
                            else -> "Open"
                        }, fontSize = 17.sp, color = p.accent
                    )
                }
                IosDivider()
                val backends = PrivilegedBackend.values()
                IosSegmentedRow("Root explorer uses", backends.map { it.label }, backends.indexOf(SettingsStore.backend),
                    subtitle = "Shizuku gives shell-level access (e.g. Android/data) without root. Start Shizuku via wireless debugging or root first.") {
                    SettingsStore.updateBackend(backends[it])
                }
            }

            // ---------------- About ----------------
            IosSection("About", "Beyond File Management.") {
                IosRow("KayX", icon = Icons.Default.FolderCopy, iconBg = Blue, subtitle = "App version $versionName · Build $versionCode")
                IosDivider(58.dp)
                IosRow("Developer", icon = Icons.Default.Person, iconBg = Purple, subtitle = "Kayroot")
                IosDivider(58.dp)
                IosRow("GitHub", icon = Icons.Default.Code, iconBg = Gray, subtitle = "github.com/KayrootYT", chevron = true,
                    onClick = { uriHandler.openUri("https://github.com/KayrootYT") })
                IosDivider(58.dp)
                IosRow("Telegram channel", icon = Icons.Default.Send, iconBg = Blue, subtitle = "t.me/KayXManager", chevron = true,
                    onClick = { uriHandler.openUri("https://t.me/KayXManager") })
                IosDivider(58.dp)
                IosRow("Open-source licences", icon = Icons.Default.Description, iconBg = Gray, chevron = true, onClick = { showLicenses = true })
            }

            IosSection {
                IosRow("Reset all settings", titleColor = Red, onClick = { confirmReset = true })
            }
        }
    }


    if (showLicenses) AlertDialog(
        onDismissRequest = { showLicenses = false },
        title = { Text("Open-source licences") },
        text = { Text("smali / baksmali 2.5.2\nBSD 3-Clause License\n© 2010 Ben Gruver\n\nFull text is in THIRD_PARTY_NOTICES.md.") },
        confirmButton = { TextButton({ showLicenses = false }) { Text("Close") } }
    )
    if (confirmSettingsImport) AlertDialog(
        onDismissRequest = { confirmSettingsImport = false; pendingSettingsImport = null },
        title = { Text("Restore KayX settings?") },
        text = { Text("Supported preferences in this backup will replace their current values. File paths, SAF permissions, network credentials and private data are excluded.") },
        confirmButton = {
            TextButton(onClick = {
                val uri = pendingSettingsImport
                confirmSettingsImport = false
                pendingSettingsImport = null
                if (uri != null) scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.IO) {
                            val json = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { reader ->
                                val value = reader.readText()
                                require(value.length <= 256 * 1024) { "Settings backup is too large" }
                                value
                            } ?: error("Cannot read settings backup")
                            SettingsBackup.restore(ctx, json)
                        }
                    }
                    if (result.isSuccess) SettingsStore.reload(ctx)
                    Toast.makeText(ctx, result.fold({ "Restored ${it} settings" }, { "Restore failed: ${it.message}" }), Toast.LENGTH_LONG).show()
                }
            }) { Text("Restore", color = Red) }
        },
        dismissButton = { TextButton(onClick = { confirmSettingsImport = false; pendingSettingsImport = null }) { Text("Cancel") } }
    )
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset all settings?") },
        text = { Text("Theme, accent and all tool preferences go back to their defaults.") },
        confirmButton = { TextButton({ SettingsStore.resetAll(); confirmReset = false }) { Text("Reset", color = Red) } },
        dismissButton = { TextButton({ confirmReset = false }) { Text("Cancel") } }
    )
}
