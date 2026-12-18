package com.kayx.manager.feature.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.R
import com.kayx.manager.data.storage.StorageScanner
import com.kayx.manager.data.storage.formatBytes
import com.kayx.manager.domain.model.Tool
import com.kayx.manager.feature.home.HomeScreen
import com.kayx.manager.feature.search.SearchScreen
import com.kayx.manager.domain.model.FileItem
import com.kayx.manager.feature.settings.SettingsScreen
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.glass.glassBackground
import com.kayx.manager.ui.ios.KayXPageHeader
import com.kayx.manager.ui.theme.LocalPalette
import com.kayx.manager.ui.theme.Accent
import com.kayx.manager.ui.theme.Fg
import com.kayx.manager.ui.theme.TextMuted
import com.kayx.manager.ui.theme.isKayXDark

private enum class MainTab(val label: String, val icon: ImageVector, val lightArtwork: Int, val darkArtwork: Int, val amoledArtwork: Int) {
    FILES("Files", Icons.Default.Folder, R.drawable.kayx_extra_nav_files, R.drawable.kayx_extra_nav_files, R.drawable.kayx_extra_nav_files),
    STORAGE("Storage", Icons.Default.PieChart, R.drawable.kayx_extra_nav_storage, R.drawable.kayx_extra_nav_storage, R.drawable.kayx_extra_nav_storage),
    TOOLS("Tools", Icons.Default.Build, R.drawable.kayx_extra_nav_tools, R.drawable.kayx_extra_nav_tools, R.drawable.kayx_extra_nav_tools),
    SETTINGS("Settings", Icons.Default.Settings, R.drawable.kayx_extra_nav_settings, R.drawable.kayx_extra_nav_settings, R.drawable.kayx_extra_nav_settings)
}

/**
 * Top-level app structure (bottom navigation):
 *  Files    - where your files are: storage, bookmarks, categories, quick folders
 *  Storage  - everything about space: cleanup, large/duplicate files, tags, private space, recycle bin
 *  Tools    - standalone tools: apps, signing keys, smali reference, terminal, streaming
 *  Settings - all preferences, grouped
 * File tools (text/hex/archive/APK/DEX/checksum...) open from a file via "Open with…".
 */
@Composable
fun MainShell(storageGranted: Boolean, onManageStorage: () -> Unit, onOpen: (String) -> Unit, onPush: (String, Tool) -> Unit, onOpenExternal: (String) -> Unit = {}) {
    val darkTheme = isKayXDark()
    val amoledTheme = SettingsStore.themeMode == com.kayx.manager.data.settings.ThemeMode.AMOLED
    // Keep a real tab history instead of forcing every Back press to Files/Home.
    // A compact string keeps the history saveable across recreation and process restore.
    var tabHistoryState by rememberSaveable { mutableStateOf("0") }
    val tabHistory = tabHistoryState.split(',').mapNotNull { it.toIntOrNull() }
        .filter { it in MainTab.values().indices }.ifEmpty { listOf(0) }
    val tab = tabHistory.last()
    val navigateToTab: (Int) -> Unit = { destination ->
        if (destination in MainTab.values().indices && destination != tab) {
            tabHistoryState = (tabHistory + destination).takeLast(16).joinToString(",")
        }
    }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = searchOpen) { searchOpen = false }
    BackHandler(enabled = !searchOpen && tabHistory.size > 1) {
        tabHistoryState = tabHistory.dropLast(1).joinToString(",")
    }
    Column(Modifier.fillMaxSize().glassBackground()) {
        Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars)) {
            AnimatedContent(
                targetState = MainTab.values()[tab],
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInHorizontally(tween(220)) { it / 14 }) togetherWith
                        (fadeOut(tween(150)) + slideOutHorizontally(tween(150)) { -it / 18 })
                },
                label = "main-tab-transition"
            ) { destination ->
            when (destination) {
                MainTab.FILES -> if (searchOpen) {
                    SearchScreen(
                        onBack = { searchOpen = false },
                        onOpenDirectory = onOpen,
                        onOpenFile = { item ->
                            val ext = item.name.substringAfterLast('.', "").lowercase()
                            val tool = when (ext) {
                                "apk" -> Tool.APK
                                "zip", "apks", "apkm", "xapk", "jar", "aar", "7z", "rar", "tar", "gz", "bz2", "xz" -> Tool.ZIP
                                "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic" -> Tool.IMAGE
                                "mp3", "m4a", "wav", "ogg", "opus", "flac", "aac" -> Tool.AUDIO
                                "mp4", "mkv", "webm", "mov", "avi", "3gp" -> Tool.VIDEO
                                "html", "htm" -> Tool.HTML
                                "ttf", "otf", "woff", "woff2" -> Tool.FONT
                                "dex" -> Tool.DEX
                                "txt", "md", "log", "json", "xml", "kt", "kts", "java", "js", "ts", "py", "sh", "css", "csv", "ini", "yaml", "yml", "toml", "properties" -> Tool.TEXT
                                else -> null
                            }
                            if (tool != null) onPush(item.path, tool) else onOpenExternal(item.path)
                        }
                    )
                } else HomeScreen(
                    onSettings = { navigateToTab(3) },
                    onApps = { onPush("", Tool.APPS) },
                    onTool = { onPush("", it) },
                    onPush = onPush,
                    onOpen = onOpen,
                    onSearch = { searchOpen = true }
                )
                MainTab.STORAGE -> StorageTab(onPush)
                MainTab.TOOLS -> ToolsTab(onPush)
                MainTab.SETTINGS -> SettingsScreen(
                    storageGranted, onManageStorage,
                    onBack = { if (tabHistory.size > 1) tabHistoryState = tabHistory.dropLast(1).joinToString(",") },
                    showBack = false,
                    onOpenCloudStorage = { onPush("", Tool.CLOUD) }
                )
            }
            }
        }
        if (!searchOpen) GlassCard(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 8.dp).height(68.dp),
            shape = RoundedCornerShape(30.dp)
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                MainTab.values().forEachIndexed { i, t ->
                    val selected = tab == i
                    val navInteraction = remember(t) { MutableInteractionSource() }
                    val navPressed by navInteraction.collectIsPressedAsState()

                    val navScale by animateFloatAsState(
                        targetValue = if (selected) 1f else .965f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                        label = "kayx-nav-scale-$i"
                    )
                    Column(
                        Modifier.weight(1f).fillMaxHeight()
                            .graphicsLayer { scaleX = navScale; scaleY = navScale }
                            .then(if (selected) Modifier.background(
                                Brush.verticalGradient(listOf(Accent.copy(alpha = if (darkTheme) .25f else .15f), Color.White.copy(alpha = if (darkTheme) .07f else .66f))),
                                RoundedCornerShape(22.dp)
                            ).border(1.dp, Brush.linearGradient(listOf(Color.White.copy(if (darkTheme) .30f else .92f), Accent.copy(.24f), Color.White.copy(.18f))), RoundedCornerShape(22.dp)) else Modifier)
                            .clickable(interactionSource = navInteraction, indication = null) { navigateToTab(i) }
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        com.kayx.manager.ui.Icon3D(
                            icon = t.icon,
                            color = if (selected) LocalPalette.current.accent else LocalPalette.current.muted,
                            size = if (selected) 34.dp else 31.dp,
                            contentDescription = t.label,
                            pressed = navPressed
                        )
                        Text(t.label, style = MaterialTheme.typography.labelSmall,
                            color = if (selected) Fg else Fg.copy(.62f), maxLines = 1)
                        Spacer(Modifier.height(2.dp))
                        Box(
                            Modifier.width(if (selected) 14.dp else 4.dp).height(3.dp)
                                .background(
                                    if (selected) Accent.copy(alpha = .92f) else Color.Transparent,
                                    RoundedCornerShape(50)
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TabPage(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().glassBackground().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        KayXPageHeader(
            title = title,
            eyebrow = "KAYX WORKSPACE",
            subtitle = when (title) {
                "Storage" -> "Understand, organise and recover your space"
                "Tools" -> "Powerful utilities, ready when you need them"
                else -> null
            }
        )
        content()
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun SectionTitle(
    text: String,
    icon: ImageVector? = null,
    tint: Color = TextMuted
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = TextMuted)
    }
}

@Composable
private fun ToolRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color = Accent,
    onClick: () -> Unit
) {
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            com.kayx.manager.ui.Icon3D(icon, tint, size = 40.dp, contentDescription = title)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 2)
            }
            Icon(Icons.Default.ChevronRight, null, tint = TextMuted)
        }
    }
}

@Composable
private fun ToolTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color = Accent,
    onClick: () -> Unit
) {
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(23.dp), onClick = onClick) {
        Column(
            Modifier.fillMaxWidth().height(132.dp).padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            com.kayx.manager.ui.Icon3D(icon, tint, size = 48.dp, contentDescription = title)
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 2)
            }
        }
    }
}

@Composable
private fun StorageTab(onPush: (String, Tool) -> Unit) {
    val a = StorageScanner.cachedAnalysis()
    val dev = remember { StorageScanner.deviceStorage() }
    TabPage("Storage") {
        dev?.let { (total, free) ->
            val used = (total - free).coerceAtLeast(0L)
            val frac = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f
            GlassCard(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                tint = Accent.copy(alpha = .10f)
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        com.kayx.manager.ui.Icon3D(Icons.Default.PieChart, Accent, size = 38.dp, contentDescription = "Device storage")
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Device storage", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                            Text("Internal shared storage", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        Text("${(frac * 100).toInt()}%", style = MaterialTheme.typography.labelLarge, color = Accent, fontWeight = FontWeight.Bold)
                    }
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(formatBytes(used), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(7.dp))
                        Text("used of ${formatBytes(total)}", style = MaterialTheme.typography.labelMedium, color = TextMuted, modifier = Modifier.padding(bottom = 4.dp))
                    }
                    Box(
                        Modifier.fillMaxWidth().height(9.dp)
                            .background(Fg.copy(alpha = .12f), RoundedCornerShape(50))
                    ) {
                        Box(
                            Modifier.fillMaxWidth(frac).fillMaxHeight()
                                .background(
                                    Brush.horizontalGradient(listOf(Accent, Accent.copy(alpha = .58f))),
                                    RoundedCornerShape(50)
                                )
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${formatBytes(free)} available", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Spacer(Modifier.weight(1f))
                        Text("Storage overview", style = MaterialTheme.typography.labelSmall, color = Accent)
                    }
                }
            }
        }
        SectionTitle("Inventory", Icons.Default.FolderOpen, Color(0xFF4D9EFF))
        ToolRow("Storage inventory", "Scan local storage and granted SAF folders · bounded and cancellable", Icons.Default.ManageSearch, Color(0xFF4D9EFF)) { onPush("", Tool.INVENTORY) }
        ToolRow("Transfer history", "Background copy/move progress, pause, resume and cancel", Icons.Default.SwapHoriz, Color(0xFF38BFC4)) { onPush("", Tool.TRANSFERS) }
        SectionTitle("Clean up", Icons.Default.CleaningServices, Color(0xFFFFA34D))
        ToolRow(
            "Space cleanup",
            a?.let { "${formatBytes((it.duplicates + it.oldVideos + it.whatsappJunk).distinctBy { f -> f.path }.sumOf { f -> f.size })} can be freed up" }
                ?: "Duplicates, old videos, junk and more",
            Icons.Default.CleaningServices,
            Color(0xFFFFA34D)
        ) { onPush("", Tool.CLEANUP) }
        ToolRow("Large files", a?.let { "${it.large.size} files · ${formatBytes(it.large.sumOf { f -> f.size })}" } ?: "100 MB and bigger", Icons.Default.Storage, Color(0xFFFFA34D)) { onPush("LARGE", Tool.CATEGORY) }
        ToolRow("Duplicate files", a?.let { "${it.duplicates.size} files · ${formatBytes(it.duplicateBytes)}" } ?: "Identical copies of the same file", Icons.Default.FileCopy, Color(0xFFE87979)) { onPush("DUPES", Tool.CATEGORY) }
        ToolRow("Old videos", a?.let { "${it.oldVideos.size} files · ${formatBytes(it.oldVideoBytes)}" } ?: "Videos older than 6 months", Icons.Default.VideoLibrary, Color(0xFFE879A8)) { onPush("OLDVIDEOS", Tool.CATEGORY) }
        SectionTitle("Organise", Icons.AutoMirrored.Filled.Label, Color(0xFFAA8BFF))
        ToolRow("Tags", "Group files with your own labels", Icons.AutoMirrored.Filled.Label, Color(0xFFAA8BFF)) { onPush("", Tool.TAGS) }
        ToolRow("Private space", "PIN-protected folder", Icons.Default.Lock, Color(0xFF43C98B)) { onPush("", Tool.PRIVATE) }
        SectionTitle("Deleted", Icons.Default.Delete, Color(0xFFE87979))
        ToolRow("Recycle bin", "Restore or permanently delete", Icons.Default.Delete, Color(0xFFE87979)) { onPush("", Tool.RECYCLE) }
    }
}

private data class ToolShortcut(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val destination: Tool
)

private data class ToolCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val tint: Color,
    val shortcuts: List<ToolShortcut>
)

@Composable
private fun ToolsTab(onPush: (String, Tool) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf("All") }
    var expandedCategory by rememberSaveable { mutableStateOf("") }
    val categories = remember {
        listOf(
        ToolCategory("Apps & APK", "Installed apps and signing", Icons.Default.Apps, Color(0xFF43C98B), listOf(
            ToolShortcut("Installed apps", "Manage installed apps", Icons.Default.Apps, Tool.APPS),
            ToolShortcut("Signing keys", "APK certificates and keys", Icons.Default.VpnKey, Tool.SIGNKEY)
        )),
        ToolCategory("File operations", "Track background transfers", Icons.Default.SwapHoriz, Color(0xFF4D9EFF), listOf(
            ToolShortcut("Transfer history", "Progress, pause, resume and cancel", Icons.Default.SwapHoriz, Tool.TRANSFERS)
        )),
        ToolCategory("Developer", "Inspect and reference code", Icons.Default.Code, Color(0xFFAA8BFF), listOf(
            ToolShortcut("Smali reference", "Browse Dalvik instructions", Icons.Default.Code, Tool.SMALI)
        )),
        ToolCategory("System", "Advanced device utilities", Icons.Default.AdminPanelSettings, Color(0xFFFFA34D), listOf(
            ToolShortcut("Terminal", "Commands and scripts", Icons.Default.Terminal, Tool.TERMINAL),
            ToolShortcut("Root explorer", "Root / Shizuku access", Icons.Default.AdminPanelSettings, Tool.ROOT)
        )),
        ToolCategory("Network & cloud", "Connect and share across devices", Icons.Default.Cloud, Color(0xFF38BFC4), listOf(
            ToolShortcut("Network storage", "FTP · FTPS · SFTP · SMB3 · WebDAV", Icons.Default.Dns, Tool.FTP),
            ToolShortcut("Cloud storage", "Google Drive · manual reconnect", Icons.Default.Cloud, Tool.CLOUD),
            ToolShortcut("Wi-Fi Share", "Send and receive using QR", Icons.Default.Wifi, Tool.WIFI_SHARE)
        )),
        ToolCategory("Media", "Play network media", Icons.Default.Movie, Color(0xFFE879A8), listOf(
            ToolShortcut("Streaming player", "Play media from a network link", Icons.Default.Movie, Tool.STREAM)
        ))
        )
    }
    val filtered = remember(query, selectedCategory, categories) {
        categories.mapNotNull { category ->
            if (selectedCategory != "All" && category.title != selectedCategory) return@mapNotNull null
            val matching = category.shortcuts.filter { shortcut ->
                query.isBlank() || listOf(category.title, category.subtitle, shortcut.title, shortcut.subtitle)
                    .any { it.contains(query.trim(), ignoreCase = true) }
            }
            if (matching.isEmpty()) null else category.copy(shortcuts = matching)
        }
    }
    TabPage("Tools") {
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp), tint = Accent.copy(alpha = .07f)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                com.kayx.manager.ui.Icon3D(Icons.Default.AutoAwesome, Accent, size = 52.dp, contentDescription = "Tools")
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Your toolkit", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Useful utilities, neatly organised by task", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    Text("${categories.sumOf { it.shortcuts.size }} tools · ${categories.size} categories", style = MaterialTheme.typography.labelSmall, color = Accent)
                }
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            placeholder = { Text("Search tools and categories…") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                }
            }
        )
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            (listOf("All") + categories.map { it.title }).forEach { label ->
                FilterChip(
                    selected = selectedCategory == label,
                    onClick = { selectedCategory = label },
                    label = { Text(label) },
                    leadingIcon = if (selectedCategory == label) ({ Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp)) }) else null
                )
            }
        }
        if (filtered.isEmpty()) {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.SearchOff, null, tint = TextMuted, modifier = Modifier.size(30.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("No matching tools", fontWeight = FontWeight.SemiBold)
                    Text("Try another keyword or choose All.", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            filtered.forEach { category ->
                val categoryExpanded = expandedCategory == category.title || query.isNotBlank() || selectedCategory != "All"
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    val categoryInteraction = remember(category.title) { MutableInteractionSource() }
                    val categoryPressed by categoryInteraction.collectIsPressedAsState()
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(interactionSource = categoryInteraction, indication = null) { expandedCategory = if (categoryExpanded) "" else category.title }
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            com.kayx.manager.ui.Icon3D(category.icon, category.tint, size = 38.dp, contentDescription = category.title, pressed = categoryPressed)
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(category.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(category.subtitle, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            }
                            Surface(color = category.tint.copy(alpha = .12f), shape = RoundedCornerShape(9.dp)) {
                                Text("${category.shortcuts.size} tools", Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    style = MaterialTheme.typography.labelSmall, color = category.tint, fontWeight = FontWeight.SemiBold)
                            }
                            Icon(
                                if (categoryExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (categoryExpanded) "Collapse ${category.title}" else "Expand ${category.title}",
                                tint = TextMuted,
                                modifier = Modifier.padding(start = 5.dp).size(22.dp)
                            )
                        }
                        Column(Modifier.fillMaxWidth().animateContentSize()) {
                            if (categoryExpanded) {
                                HorizontalDivider(color = TextMuted.copy(alpha = .16f))
                                Spacer(Modifier.height(8.dp))
                                if (category.shortcuts.size == 1) {
                                    val item = category.shortcuts.first()
                                    ToolRow(item.title, item.subtitle, item.icon, category.tint) { onPush("", item.destination) }
                                } else {
                                    category.shortcuts.chunked(2).forEach { row ->
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                            row.forEach { item ->
                                                Box(Modifier.weight(1f)) {
                                                    ToolTile(item.title, item.subtitle, item.icon, category.tint) { onPush("", item.destination) }
                                                }
                                            }
                                            if (row.size == 1) Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        SectionTitle("FILE-BASED TOOLS", Icons.Default.Description, Color(0xFFAA8BFF))
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Info, null, tint = Accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    "Text editor, Hex editor, Archive, APK, DEX, Resources, Checksums, Image, Audio, Video and Font tools open from Files. Select a file and choose Open with…",
                    style = MaterialTheme.typography.bodySmall, color = TextMuted
                )
            }
        }
    }
}
