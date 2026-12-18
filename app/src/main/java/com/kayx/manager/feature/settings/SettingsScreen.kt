package com.kayx.manager.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.kayx.manager.data.settings.KayXDesignTheme
import com.kayx.manager.data.filesystem.SafRepository
import com.kayx.manager.domain.model.SearchMode
import com.kayx.manager.domain.model.SortBy
import com.kayx.manager.ui.glass.GlassCard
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
fun SettingsScreen(storageGranted: Boolean, onManageStorage: () -> Unit, onBack: () -> Unit, showBack: Boolean = true, onOpenSaf: (Uri) -> Unit = {}, onOpenCloudStorage: () -> Unit = {}) {
    BackHandler(enabled = showBack, onBack = onBack)
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var sectionQuery by rememberSaveable { mutableStateOf("") }
    var selectedSettingsCategory by rememberSaveable { mutableStateOf("All") }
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
        if (showBack) {
            GlassCard(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                shape = RoundedCornerShape(20.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onBack)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "Back",
                        tint = p.accent, modifier = Modifier.size(28.dp))
                    Text("Back", color = p.accent, fontSize = 16.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text("SETTINGS", color = p.muted, fontSize = 10.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, letterSpacing = 1.1.sp)
                }
            }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            KayXPageHeader(title = "Settings", eyebrow = "KAYX WORKSPACE",
                subtitle = "Personalise and control every part of your file workspace")
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), tint = p.accent.copy(alpha = .07f)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Tune, p.accent, size = 52.dp, contentDescription = "Settings")
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Control center", style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = p.fg)
                        Text("Personalise your KayX workspace", style = MaterialTheme.typography.bodySmall, color = p.muted)
                        Text("17 groups · Appearance, Files, Editors, Storage and System", style = MaterialTheme.typography.labelSmall, color = p.accent)
                    }
                }
            }
            OutlinedTextField(value = sectionQuery, onValueChange = { sectionQuery = it },
                modifier = Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(18.dp),
                placeholder = { Text("Search settings and categories…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search settings") },
                trailingIcon = {
                    if (sectionQuery.isNotEmpty()) IconButton(onClick = { sectionQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear settings search")
                    }
                })
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("All", "Appearance", "Files", "Editors", "Storage", "System").forEach { category ->
                    FilterChip(selected = selectedSettingsCategory == category,
                        onClick = { selectedSettingsCategory = category }, label = { Text(category) },
                        leadingIcon = if (selectedSettingsCategory == category) ({ Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) }) else null)
                }
            }
            if (sectionQuery.isNotBlank() && !settingsSectionIndex.any { it.contains(sectionQuery.trim(), ignoreCase = true) }) {
                GlassCard(Modifier.fillMaxWidth().padding(horizontal = 14.dp), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.SearchOff, contentDescription = null, tint = p.muted, modifier = Modifier.size(28.dp))
                        Text("No matching settings group", color = p.fg, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        Text("Try a term like appearance, delete, search, cloud or editor.", color = p.muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            // ---------------- Appearance ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Appearance", "AMOLED uses a pure black background — saves battery on OLED screens.", collapsible = true) {
                val modes = ThemeMode.values()
                IosSegmentedRow("Appearance mode", modes.map { it.label }, modes.indexOf(SettingsStore.themeMode)) { SettingsStore.updateThemeMode(modes[it]) }
                IosDivider()
                KayXThemeStudio()
                IosDivider()
                IosSwitchRow("3D icons", SettingsStore.icons3d, SettingsStore::updateIcons3d,
                    icon = Icons.Default.ViewInAr, iconBg = Purple, subtitle = "Glossy dimensional icons with a subtle flip on selection.")
                IosDivider()
                IosSwitchRow("Folder icons reflect contents", SettingsStore.folderIcons, SettingsStore::updateFolderIcons,
                    icon = Icons.Default.Folder, iconBg = Orange, subtitle = "Use image, video, music or document artwork for folders when available.")
            }

            SettingsSection(sectionQuery, selectedSettingsCategory, "Design theme", "Choose the visual style used across KayX. This is independent of Light, Dark and AMOLED appearance mode.", collapsible = true) {
                KayXDesignTheme.values().forEachIndexed { index, theme ->
                    IosRow(
                        title = theme.label,
                        subtitle = theme.subtitle,
                        icon = Icons.Default.Palette,
                        iconBg = when (theme) {
                            KayXDesignTheme.LIQUID_GLASS -> Blue
                            KayXDesignTheme.NOTHING_MATRIX -> Green
                            KayXDesignTheme.TITANIUM_LUXURY -> Gray
                            KayXDesignTheme.AURORA_GLASS -> Purple
                            KayXDesignTheme.CRYSTAL_LIGHT -> Teal
                            KayXDesignTheme.AMOLED_PRO -> Color.Black
                        },
                        onClick = { SettingsStore.updateDesignTheme(theme) }
                    ) {
                        RadioButton(
                            selected = SettingsStore.designTheme == theme,
                            onClick = { SettingsStore.updateDesignTheme(theme) }
                        )
                    }
                    if (index != KayXDesignTheme.values().lastIndex) IosDivider(58.dp)
                }
            }

            SettingsSection(sectionQuery, selectedSettingsCategory, "Accent & background", "Customize the accent color and the static background artwork. Effects remain lightweight while scrolling.", collapsible = true) {
                val accents = AccentChoice.values()
                IosSegmentedRow(
                    "Accent color",
                    accents.map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } },
                    accents.indexOf(SettingsStore.accent)
                ) { SettingsStore.updateAccent(accents[it]) }
                IosDivider()
                val backgrounds = BgStyle.values()
                IosSegmentedRow(
                    "Background effect",
                    backgrounds.map { it.label },
                    backgrounds.indexOf(SettingsStore.bgStyle)
                ) { SettingsStore.updateBgStyle(backgrounds[it]) }
            }

            // ---------------- File manager ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "File manager", "Defaults apply when you open the browser. You can still change them from the ⋮ menu.", collapsible = true) {
                IosSwitchRow("Show hidden files", SettingsStore.showHidden, SettingsStore::updateShowHidden, Icons.Default.VisibilityOff, Gray)
                IosDivider(58.dp)
                IosSwitchRow("Dual pane by default", SettingsStore.dualPane, SettingsStore::updateDualPane, Icons.Default.ViewColumn, Blue)
                IosDivider(58.dp)
                IosSwitchRow("Dual pane: swipe tabs (full screen)", SettingsStore.dualTabs, SettingsStore::updateDualTabs, Icons.Default.ViewColumn, Blue)
                IosDivider(58.dp)
                IosSwitchRow("Confirm before delete", SettingsStore.confirmDelete, SettingsStore::updateConfirmDelete, Icons.Default.Delete, Red)
                IosDivider(58.dp)
                IosSwitchRow("Use Recycle Bin", SettingsStore.useRecycleBin, SettingsStore::updateUseRecycleBin,
                    Icons.Default.DeleteSweep, Red, subtitle = "On: move deletions to Recycle Bin. Off: delete permanently after confirmation.")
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
            SettingsSection(sectionQuery, selectedSettingsCategory, "File search", "Regex is case-insensitive. Filename search checks all nested folders and reuses a short-lived index for faster repeat searches.", collapsible = true) {
                val modes = SearchMode.values()
                IosSegmentedRow("Filename matching", modes.map { it.label }, modes.indexOf(SettingsStore.searchMode)) { SettingsStore.updateSearchMode(modes[it]) }
                IosDivider()
                val day = 86_400_000L
                val ages = listOf(0L, day, 7 * day, 30 * day)
                IosSegmentedRow("Modified within", listOf("Any", "24 h", "7 days", "30 days"), ages.indexOf(SettingsStore.searchAgeMs).coerceAtLeast(0)) { SettingsStore.updateSearchAge(ages[it]) }
            }

            // ---------------- Bookmarks ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Bookmarks", "Add bookmarks from the browser's ⋮ menu. Long-press one on Home to remove it.", collapsible = true) {
                IosRow("Saved bookmarks", icon = Icons.Default.Bookmark, iconBg = Orange) {
                    Text("${SettingsStore.bookmarks.size}", fontSize = 17.sp, color = p.muted)
                }
                IosDivider()
                IosSegmentedRow("Add new bookmarks at", listOf("Bottom", "Top"), if (SettingsStore.bookmarksOnTop) 1 else 0) { SettingsStore.updateBookmarksOnTop(it == 1) }
            }

            // ---------------- Home folder ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Home folder", "Use Set as Home from the Files tab's folder menu. The Home screen opens this location; clear it to return to shared storage.", collapsible = true) {
                val savedHome = SettingsStore.homePath
                IosRow(
                    title = "Current Home folder",
                    subtitle = savedHome.ifBlank { "Default · shared storage" },
                    icon = Icons.Default.Home,
                    iconBg = Blue,
                    trailing = {
                        if (savedHome.isNotBlank()) IconButton(onClick = { SettingsStore.updateHomePath("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Reset Home folder")
                        }
                    }
                )
            }

            // ---------------- Per-extension open defaults ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Default file actions", "Set a default from the Files tab's Open with… dialog. Review or remove saved defaults here.", collapsible = true) {
                val defaults = SettingsStore.openDefaults.toSortedMap()
                if (defaults.isEmpty()) {
                    Text("No custom file-opening defaults are set.", color = p.muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                } else {
                    defaults.forEach { (extension, target) ->
                        IosRow(
                            title = ".$extension",
                            subtitle = if (target.startsWith("b:")) "Built-in · ${target.removePrefix("b:")}" else "App · ${target.removePrefix("a:").substringBefore('/')}",
                            icon = Icons.Default.Description,
                            iconBg = Blue,
                            trailing = {
                                IconButton(onClick = { SettingsStore.setDefaultOpen(extension, null) }) {
                                    Icon(Icons.Default.Close, contentDescription = "Remove .$extension default")
                                }
                            }
                        )
                    }
                }
            }

            // ---------------- Settings backup ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Settings backup", "Export and restore appearance and tool preferences. File paths, SAF grants, credentials and private data are never included.", collapsible = true) {
                IosRow("Export settings", icon = Icons.Default.FileUpload, iconBg = Blue, chevron = true,
                    onClick = { exportSettingsPicker.launch("KayX-settings.json") })
                IosDivider(58.dp)
                IosRow("Import settings", icon = Icons.Default.FileDownload, iconBg = Teal, chevron = true,
                    onClick = { importSettingsPicker.launch(arrayOf("application/json", "text/*")) })
            }

            // ---------------- Text editor ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Text editor", "Backup copies are saved next to the file as name.ext.bak.", collapsible = true) {
                IosRow("Font size", icon = Icons.Default.FormatSize, iconBg = Orange, subtitle = "${SettingsStore.editorFontSize} sp") {
                    IosStepper(SettingsStore.editorFontSize, SettingsStore::updateEditorFontSize, 10..24)
                }
                IosDivider(58.dp)
                IosSwitchRow("Syntax highlighting", SettingsStore.syntaxHighlight, SettingsStore::updateSyntaxHighlight, Icons.Default.Code, Blue, subtitle = "XML, HTML, JSON, Smali, code (files up to 200 KB)")
                IosDivider(58.dp)
                IosSwitchRow("Create .bak on save", SettingsStore.editorBackup, SettingsStore::updateEditorBackup, Icons.Default.Save, Green)
                IosDivider(58.dp)
                IosSwitchRow("Soft wrap", SettingsStore.editorSoftWrap, SettingsStore::updateEditorSoftWrap, Icons.Default.Description, Blue)
                IosDivider(58.dp)
                IosSwitchRow("Code completion", SettingsStore.editorCompletion, SettingsStore::updateEditorCompletion, Icons.Default.Code, Purple,
                    subtitle = "Auto-close pairs and auto-indent.")
                IosDivider(58.dp)
                IosSwitchRow("Smooth editor mode", SettingsStore.editorSmooth, SettingsStore::updateEditorSmooth, Icons.Default.Timeline, Teal,
                    subtitle = "Disable syntax highlighting for smoother editing.")
            }

            // ---------------- Hex viewer ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Hex editor", collapsible = true) {
                val opts = listOf(4, 8, 12)
                IosSegmentedRow("Bytes per row", opts.map { "$it" }, opts.indexOf(SettingsStore.hexBytesPerRow).coerceAtLeast(0)) {
                    SettingsStore.updateHexBytes(opts[it])
                }
            }

            // ---------------- Image viewer ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Image viewer", collapsible = true) {
                val opts = listOf(4f, 8f, 16f)
                IosSegmentedRow("Maximum zoom", opts.map { "${it.toInt()}×" }, opts.indexOf(SettingsStore.maxZoom).coerceAtLeast(1)) {
                    SettingsStore.updateMaxZoom(opts[it])
                }
            }

            // ---------------- HTML preview ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "HTML preview", "Opens .html files in a built-in viewer. Local files only; no network access is added.", collapsible = true) {
                IosSwitchRow("Enable JavaScript", SettingsStore.htmlJavaScript, SettingsStore::updateHtmlJavaScript, Icons.Default.Language, Teal)
                IosDivider()
                IosSegmentedRow("When tapping an HTML file", listOf("Ask", "Edit", "Preview"), SettingsStore.htmlTapAction) {
                    SettingsStore.updateHtmlTapAction(it)
                }
            }

            // ---------------- Storage ----------------
            SettingsSection(sectionQuery, selectedSettingsCategory, "Storage access", collapsible = true) {
                IosRow("Cloud storage accounts", icon = Icons.Default.Cloud, iconBg = Blue, chevron = true,
                    subtitle = "Connect and manage your Google Drive account", onClick = onOpenCloudStorage)
                IosDivider(58.dp)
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
            SettingsSection(sectionQuery, selectedSettingsCategory, "Advanced access", "Checking root may show a permission prompt from your root manager. Shizuku shows its own permission dialog.", collapsible = true) {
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
            SettingsSection(sectionQuery, selectedSettingsCategory, "About", "Beyond File Management.", collapsible = true) {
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

            SettingsSection(sectionQuery, selectedSettingsCategory, header = "Maintenance", collapsible = true) {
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


private val settingsSectionIndex = listOf(
    "Appearance theme light dark amoled transparent 3d icons folders",
    "Design theme liquid glass matrix titanium aurora crystal",
    "Accent background color effect",
    "File manager hidden dual pane swipe delete recycle bin sounds sort",
    "File search regex filename modified age",
    "Bookmarks saved bookmark top bottom",
    "Home folder path reset",
    "Default file actions extensions open with",
    "Settings backup export import restore",
    "Text editor font size syntax highlighting backup wrap completion",
    "Hex editor bytes row",
    "Image viewer zoom",
    "HTML preview javascript tap edit preview",
    "Storage access cloud google drive SD card SAF all files",
    "Advanced access root Shizuku permission",
    "About version licenses",
    "Maintenance reset diagnostics cache"
)

@Composable
private fun SettingsSection(
    query: String,
    selectedCategory: String,
    header: String? = null,
    footer: String? = null,
    collapsible: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val searchable = when (header) {
        "Appearance" -> settingsSectionIndex[0]
        "Design theme" -> settingsSectionIndex[1]
        "Accent & background" -> settingsSectionIndex[2]
        "File manager" -> settingsSectionIndex[3]
        "File search" -> settingsSectionIndex[4]
        "Bookmarks" -> settingsSectionIndex[5]
        "Home folder" -> settingsSectionIndex[6]
        "Default file actions" -> settingsSectionIndex[7]
        "Settings backup" -> settingsSectionIndex[8]
        "Text editor" -> settingsSectionIndex[9]
        "Hex editor" -> settingsSectionIndex[10]
        "Image viewer" -> settingsSectionIndex[11]
        "HTML preview" -> settingsSectionIndex[12]
        "Storage access" -> settingsSectionIndex[13]
        "Advanced access" -> settingsSectionIndex[14]
        "About" -> settingsSectionIndex[15]
        "Maintenance" -> settingsSectionIndex[16]
        else -> header.orEmpty()
    }
    val group = when (header) {
        "Appearance", "Design theme", "Accent & background" -> "Appearance"
        "File manager", "File search", "Bookmarks", "Home folder", "Default file actions" -> "Files"
        "Settings backup", "Text editor", "Hex editor", "Image viewer", "HTML preview" -> "Editors"
        "Storage access" -> "Storage"
        "Advanced access", "About", "Maintenance" -> "System"
        else -> "All"
    }
    val visible = (selectedCategory == "All" || selectedCategory == group) &&
        (query.isBlank() || searchable.contains(query.trim(), ignoreCase = true) || footer?.contains(query.trim(), ignoreCase = true) == true)
    val p = LocalPalette.current
    val sectionIcon = when (header) {
        "Appearance", "Design theme", "Accent & background" -> Icons.Default.Palette
        "File manager" -> Icons.Default.Folder
        "File search" -> Icons.Default.Search
        "Bookmarks" -> Icons.Default.Bookmark
        "Home folder" -> Icons.Default.Home
        "Default file actions" -> Icons.Default.OpenInNew
        "Settings backup" -> Icons.Default.Backup
        "Text editor" -> Icons.Default.Edit
        "Hex editor" -> Icons.Default.Memory
        "Image viewer" -> Icons.Default.Image
        "HTML preview" -> Icons.Default.Language
        "Storage access" -> Icons.Default.Storage
        "Advanced access" -> Icons.Default.AdminPanelSettings
        "About" -> Icons.Default.Info
        else -> Icons.Default.Tune
    }
    val sectionTint = when (group) {
        "Appearance" -> Color(0xFFAA8BFF)
        "Files" -> Color(0xFF4D9EFF)
        "Editors" -> Color(0xFFE879A8)
        "Storage" -> Color(0xFF38BFC4)
        else -> Color(0xFFFFA34D)
    }
    val headerInteraction = remember(header) { MutableInteractionSource() }
    val headerPressed by headerInteraction.collectIsPressedAsState()
    var expanded by rememberSaveable(header) { mutableStateOf(!collapsible || header == "Appearance") }
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(150)) + expandVertically(tween(190)),
        exit = fadeOut(tween(110)) + shrinkVertically(tween(150))) {
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).animateContentSize()) {
                Row(Modifier.fillMaxWidth().clickable(interactionSource = headerInteraction, indication = null, enabled = collapsible) { expanded = !expanded }.padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    com.kayx.manager.ui.Icon3D(sectionIcon, sectionTint, size = 38.dp, contentDescription = header ?: "Settings", pressed = headerPressed)
                    Spacer(Modifier.width(11.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(header.orEmpty(), style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = p.fg)
                        Text(footer ?: "$group settings and preferences", style = MaterialTheme.typography.labelSmall, color = p.muted, maxLines = 2)
                    }
                    Surface(color = sectionTint.copy(alpha = .12f), shape = RoundedCornerShape(9.dp)) {
                        Text("Settings", Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall, color = sectionTint, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    }
                    Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (expanded) "Collapse " + header.orEmpty() else "Expand " + header.orEmpty(),
                        tint = p.muted, modifier = Modifier.padding(start = 5.dp).size(22.dp))
                }
                Column(Modifier.fillMaxWidth().animateContentSize()) {
                    if (!collapsible || expanded) {
                        HorizontalDivider(color = p.muted.copy(alpha = .16f))
                        Spacer(Modifier.height(8.dp))
                        content()
                    }
                }
            }
        }
    }
}
