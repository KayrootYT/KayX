package com.kayx.manager.feature.main

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
    var tab by rememberSaveable { mutableStateOf(0) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var showGlassStudio by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = searchOpen) { searchOpen = false }
    BackHandler(enabled = !searchOpen && tab != 0) { tab = 0 }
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
                    onSettings = { tab = 3 },
                    onApps = { onPush("", Tool.APPS) },
                    onTool = { onPush("", it) },
                    onPush = onPush,
                    onOpen = onOpen,
                    onSearch = { searchOpen = true }
                )
                MainTab.STORAGE -> StorageTab(onPush)
                MainTab.TOOLS -> ToolsTab(onPush)
                MainTab.SETTINGS -> if (showGlassStudio) {
                    com.kayx.manager.feature.settings.KayXLiquidGlassStudioScreen(onBack = { showGlassStudio = false })
                } else {
                    SettingsScreen(
                        storageGranted, onManageStorage,
                        onBack = { tab = 0 },
                        showBack = false,
                        onOpenGlassStudio = { showGlassStudio = true }
                    )
                }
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
                    val navColor = when (i) {
                        0 -> Color(0xFFFFC928)
                        1 -> Color(0xFF55A8FF)
                        2 -> Color(0xFFB7C8E8)
                        else -> Color(0xFFB7A5F5)
                    }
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
                            .clickable(interactionSource = navInteraction, indication = null) { tab = i }
                            .padding(vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (SettingsStore.icons3d) {
                            val artwork = when {
                                amoledTheme -> t.amoledArtwork
                                darkTheme -> t.darkArtwork
                                else -> t.lightArtwork
                            }
                            Image(
                                painter = painterResource(artwork),
                                contentDescription = t.label,
                                modifier = Modifier.size(if (selected) 34.dp else 31.dp)
                                    .graphicsLayer {
                                        scaleX = if (navPressed) .94f else 1f
                                        scaleY = if (navPressed) .94f else 1f
                                    }
                            )
                        } else {
                            Icon(
                                imageVector = t.icon,
                                contentDescription = t.label,
                                tint = navColor,
                                modifier = Modifier.size(if (selected) 29.dp else 26.dp)
                            )
                        }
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
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth().height(1.dp).background(
            Brush.horizontalGradient(listOf(Color.Transparent, Accent.copy(alpha = .48f), Color.Transparent))
        ))
        content()
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = TextMuted)

@Composable
private fun ToolRow(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier.size(48.dp).background(
                    Brush.linearGradient(listOf(Accent.copy(.22f), Accent.copy(.07f))),
                    RoundedCornerShape(16.dp)
                ).border(1.dp, Accent.copy(.24f), RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                com.kayx.manager.ui.KayXLiquidGlassIcon(kind = title, tint = Accent, size = 34.dp, glyph = icon)
            }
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
private fun ToolTile(title: String, subtitle: String, icon: ImageVector, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(23.dp), onClick = onClick) {
        Column(
            Modifier.fillMaxWidth().height(142.dp).padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                Modifier.size(48.dp).background(
                    Brush.linearGradient(listOf(Accent.copy(.26f), Accent.copy(.07f))),
                    RoundedCornerShape(17.dp)
                ).border(1.dp, Accent.copy(.28f), RoundedCornerShape(17.dp)),
                contentAlignment = Alignment.Center
            ) { com.kayx.manager.ui.Icon3D(icon, Accent, size = 29.dp, contentDescription = title) }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                        Box(
                            Modifier.size(42.dp).background(
                                Brush.linearGradient(listOf(Accent.copy(.28f), Accent.copy(.08f))),
                                RoundedCornerShape(15.dp)
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            com.kayx.manager.ui.KayXLiquidGlassIcon(kind = "Device storage", tint = Accent, size = 34.dp, glyph = Icons.Default.PieChart)
                        }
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
        SectionTitle("Clean up")
        ToolRow(
            "Space cleanup",
            a?.let { "${formatBytes((it.duplicates + it.oldVideos + it.whatsappJunk).distinctBy { f -> f.path }.sumOf { f -> f.size })} can be freed up" }
                ?: "Duplicates, old videos, junk and more",
            Icons.Default.CleaningServices
        ) { onPush("", Tool.CLEANUP) }
        ToolRow("Large files", a?.let { "${it.large.size} files · ${formatBytes(it.large.sumOf { f -> f.size })}" } ?: "100 MB and bigger", Icons.Default.Storage) { onPush("LARGE", Tool.CATEGORY) }
        ToolRow("Duplicate files", a?.let { "${it.duplicates.size} files · ${formatBytes(it.duplicateBytes)}" } ?: "Identical copies of the same file", Icons.Default.FileCopy) { onPush("DUPES", Tool.CATEGORY) }
        ToolRow("Old videos", a?.let { "${it.oldVideos.size} files · ${formatBytes(it.oldVideoBytes)}" } ?: "Videos older than 6 months", Icons.Default.VideoLibrary) { onPush("OLDVIDEOS", Tool.CATEGORY) }
        SectionTitle("Organise")
        ToolRow("Tags", "Group files with your own labels", Icons.AutoMirrored.Filled.Label) { onPush("", Tool.TAGS) }
        ToolRow("Private space", "PIN-protected folder", Icons.Default.Lock) { onPush("", Tool.PRIVATE) }
        SectionTitle("Deleted")
        ToolRow("Recycle bin", "Restore or permanently delete", Icons.Default.Delete) { onPush("", Tool.RECYCLE) }
    }
}

@Composable
private fun ToolsTab(onPush: (String, Tool) -> Unit) {
    TabPage("Tools") {
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(54.dp).background(
                        Brush.linearGradient(listOf(Accent.copy(.30f), Accent.copy(.08f))),
                        RoundedCornerShape(19.dp)
                    ), contentAlignment = Alignment.Center
                ) { com.kayx.manager.ui.KayXLiquidGlassIcon(kind = "Tools", tint = Accent, size = 36.dp, glyph = Icons.Default.AutoAwesome) }
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Power tools", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("A focused workspace for apps, system and network tasks", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
        }
        SectionTitle("APPS & APK")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { ToolTile("Installed apps", "Manage apps", Icons.Default.Apps) { onPush("", Tool.APPS) } }
            Box(Modifier.weight(1f)) { ToolTile("Signing keys", "APK certificates", Icons.Default.VpnKey) { onPush("", Tool.SIGNKEY) } }
        }
        ToolRow("Smali reference", "Instruction look-up", Icons.Default.Code) { onPush("", Tool.SMALI) }
        SectionTitle("SYSTEM")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { ToolTile("Terminal", "Commands & scripts", Icons.Default.Terminal) { onPush("", Tool.TERMINAL) } }
            Box(Modifier.weight(1f)) { ToolTile("Root explorer", "Root / Shizuku access", Icons.Default.AdminPanelSettings) { onPush("", Tool.ROOT) } }
        }
        SectionTitle("NETWORK & MEDIA")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) { ToolTile("Network storage", "FTP · SFTP · SMB3", Icons.Default.Dns) { onPush("", Tool.FTP) } }
            Box(Modifier.weight(1f)) { ToolTile("Streaming player", "Play from a link", Icons.Default.Movie) { onPush("", Tool.STREAM) } }
        }
        SectionTitle("FILE TOOLS")
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Default.Info, null, tint = Accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    "Text editor, Hex editor, Archive, APK, DEX, Resources (arsc), Checksums, Image, Font and more open from a file: choose a file in Files, then Open with…",
                    style = MaterialTheme.typography.bodySmall, color = TextMuted
                )
            }
        }
    }
}
