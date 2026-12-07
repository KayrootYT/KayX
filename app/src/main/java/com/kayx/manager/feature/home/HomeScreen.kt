package com.kayx.manager.feature.home

import com.kayx.manager.R
import com.kayx.manager.ui.KayXLiquidGlassIcon

import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Send
import com.kayx.manager.ui.theme.Fg

import android.os.Environment
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect as AndroidRect
import android.os.Build
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.geometry.Rect as ComposeRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.kayx.manager.ui.experimental.KayXWindowBackdropCapture
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.ceil
import kotlin.math.floor
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import android.os.StatFs
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.kayx.manager.domain.model.Tool
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.style.TextOverflow
import com.kayx.manager.data.filesystem.RecentFiles
import com.kayx.manager.data.settings.SettingsStore
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.glass.glassBackground
import com.kayx.manager.ui.theme.Accent
import com.kayx.manager.ui.theme.Accent2
import com.kayx.manager.ui.theme.TextMuted
import java.io.File
import android.widget.Toast
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.BarcodeCallback
import androidx.compose.ui.text.style.TextAlign
import com.kayx.manager.data.storage.Category
import com.kayx.manager.data.storage.PrivateSpace
import com.kayx.manager.data.storage.QuickAccess
import com.kayx.manager.data.storage.ScanFile
import com.kayx.manager.data.storage.StorageScanner
import com.kayx.manager.data.storage.TagStore
import com.kayx.manager.data.storage.formatBytes
import com.kayx.manager.data.storage.MediaCounts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible

@Composable
fun HomeScreen(onSettings: () -> Unit, onApps: () -> Unit = {}, onTool: (Tool) -> Unit = {}, onPush: (String, Tool) -> Unit = { _, _ -> }, onOpen: (String) -> Unit, onSearch: () -> Unit = {}) {
    val ctx = LocalContext.current
    val root = Environment.getExternalStorageDirectory()
    var showQrScanner by remember { mutableStateOf(false) }

    // One debounced Window snapshot supplies every visible Home glass icon.
    val glassBounds = remember { mutableStateMapOf<String, ComposeRect>() }
    val glassBackdrops = remember { mutableStateMapOf<String, Bitmap>() }
    var homeViewport by remember { mutableStateOf<ComposeRect?>(null) }
    val homeWindow = remember(ctx) { ctx.findActivity()?.window }
    val captureActive = remember { AtomicBoolean(true) }

    DisposableEffect(Unit) {
        captureActive.set(true)
        onDispose {
            captureActive.set(false)
            glassBackdrops.values.toList().forEach { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            glassBackdrops.clear()
            glassBounds.clear()
        }
    }

    LaunchedEffect(glassBounds.toMap(), homeViewport, homeWindow) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || homeWindow == null) return@LaunchedEffect
        delay(160) // Coalesce layout and scroll changes; never capture every frame.

        val viewport = homeViewport ?: return@LaunchedEffect
        val visible = glassBounds.toMap().filterValues { bounds ->
            bounds.width > 0f && bounds.height > 0f &&
                bounds.right > viewport.left && bounds.left < viewport.right &&
                bounds.bottom > viewport.top && bounds.top < viewport.bottom
        }
        if (visible.isEmpty()) {
            glassBackdrops.values.toList().forEach { if (!it.isRecycled) it.recycle() }
            glassBackdrops.clear()
            return@LaunchedEffect
        }

        // PixelCopy uses Window coordinates; add a safety border around each icon.
        val sourceLeft = floor(visible.values.minOf { it.left }).toInt() - 2
        val sourceTop = floor(visible.values.minOf { it.top }).toInt() - 2
        val sourceRight = ceil(visible.values.maxOf { it.right }).toInt() + 2
        val sourceBottom = ceil(visible.values.maxOf { it.bottom }).toInt() + 2
        val source = AndroidRect(sourceLeft, sourceTop, sourceRight, sourceBottom)
        val exclusions = visible.mapValues { (_, bounds) ->
            AndroidRect(
                floor(bounds.left).toInt() - sourceLeft,
                floor(bounds.top).toInt() - sourceTop,
                ceil(bounds.right).toInt() - sourceLeft,
                ceil(bounds.bottom).toInt() - sourceTop
            )
        }

        KayXWindowBackdropCapture.captureBatchExcluding(homeWindow, source, exclusions) { result ->
            if (!captureActive.get()) {
                result.values.forEach { if (!it.isRecycled) it.recycle() }
            } else {
                val previous = glassBackdrops.values.toList()
                glassBackdrops.clear()
                previous.forEach { if (!it.isRecycled) it.recycle() }
                result.forEach { (key, bitmap) -> glassBackdrops[key] = bitmap }
            }
        }
    }

    val reportGlassBounds: (String, ComposeRect?) -> Unit = { key, bounds ->
        if (bounds == null || bounds.width <= 0f || bounds.height <= 0f) {
            glassBounds.remove(key)
        } else if (glassBounds[key] != bounds) {
            glassBounds[key] = bounds
        }
    }

    if (showQrScanner) {
        Dialog(onDismissRequest = { showQrScanner = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.88f),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
                tonalElevation = 8.dp
            ) {
                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Scan QR code", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = { showQrScanner = false }) { Icon(Icons.Default.Close, contentDescription = "Close scanner") }
                    }
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().height(300.dp),
                        factory = { viewContext ->
                            DecoratedBarcodeView(viewContext).apply {
                                decodeSingle(object : BarcodeCallback {
                                    override fun barcodeResult(result: com.journeyapps.barcodescanner.BarcodeResult?) {
                                        val scanned = result?.text?.takeIf { it.isNotBlank() } ?: return
                                        post {
                                            val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Scanned code", scanned))
                                            Toast.makeText(ctx, "Scanned content copied", Toast.LENGTH_SHORT).show()
                                            showQrScanner = false
                                        }
                                    }
                                    override fun possibleResultPoints(points: List<com.google.zxing.ResultPoint>?) = Unit
                                })
                                resume()
                            }
                        },
                        onRelease = { it.pause() }
                    )
                    Text("Point your camera at a QR code or barcode", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize()
            .onGloballyPositioned { homeViewport = it.boundsInWindow() }
            .statusBarsPadding()
            .navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        // Premium file-manager identity header inspired by the supplied dashboard references.
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("KAYX  •  YOUR SPACE", style = MaterialTheme.typography.labelSmall, color = Accent, fontWeight = FontWeight.Bold, letterSpacing = 1.55.sp)
                Text("Your files.", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, letterSpacing = (-.65).sp)
                Text("A calmer way to manage everything", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
            GlassCard(Modifier.size(46.dp), shape = RoundedCornerShape(16.dp), onClick = { showQrScanner = true }) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.QrCodeScanner, Accent, size = 27.dp, contentDescription = "Scan")
                }
            }
            Spacer(Modifier.width(9.dp))
            GlassCard(Modifier.size(46.dp), shape = RoundedCornerShape(16.dp), onClick = onSettings) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Settings, Accent, size = 27.dp, contentDescription = "Settings")
                }
            }
        }
        // Single, full-width search surface. Scan and Settings live only in the header.
        GlassCard(
            Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(22.dp),
            onClick = onSearch
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, tint = TextMuted, modifier = Modifier.size(23.dp))
                Spacer(Modifier.width(12.dp))
                Text("Search files and folders...", Modifier.weight(1f), color = TextMuted, style = MaterialTheme.typography.bodyLarge)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = TextMuted.copy(alpha = .7f), modifier = Modifier.size(18.dp))
            }
        }
        DeviceStorageSnapshot(root.absolutePath) { onOpen(root.absolutePath) }
        val marks = SettingsStore.bookmarks
        var removeMark by remember { mutableStateOf<String?>(null) }
        if (marks.isNotEmpty()) {
            Text("Bookmarks", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                marks.forEach { m ->
                    GlassCard(shape = RoundedCornerShape(13.dp), onClick = { onOpen(m) }, onLongClick = { removeMark = m }) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Bookmark, null, tint = Accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(m.substringAfterLast('/').ifEmpty { "/" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
        removeMark?.let { m ->
            AlertDialog(
                onDismissRequest = { removeMark = null },
                title = { Text("Remove bookmark?") }, text = { Text(m) },
                confirmButton = { TextButton({ SettingsStore.removeBookmark(m); removeMark = null }) { Text("Remove", color = Color(0xFFFF6B6B)) } },
                dismissButton = { TextButton({ removeMark = null }) { Text("Cancel") } }
            )
        }
        // File categories with live counts
        val counts by produceState(emptyMap<String, Int?>()) {
            value = withContext(Dispatchers.IO) {
                val m = HashMap<String, Int?>()
                Category.values().forEach { m[it.name] = MediaCounts.category(ctx, it) }
                QuickAccess.targets.forEach { m["QA:" + it.name] = MediaCounts.folders(ctx, it.dirs) }
                m["QA:Apps"] = runCatching { ctx.packageManager.getInstalledApplications(0).size }.getOrDefault(0)
                m["QA:Private"] = runInterruptible { PrivateSpace.fileCount(ctx) }
                m
            }
        }
        fun num(v: Int?) = v?.let { "%,d".format(it) } ?: "…"
        fun cnt(c: Category) = num(counts[c.name])
        val cats = listOf(
            CatTile("Images", Icons.Default.Image, Color(0xFF4A90F5), cnt(Category.IMAGES), artworkRes = R.drawable.home3d_images) { onPush(Category.IMAGES.name, Tool.CATEGORY) },
            CatTile("Videos", Icons.Default.PlayArrow, Color(0xFFEF5B6B), cnt(Category.VIDEOS), artworkRes = R.drawable.home3d_videos) { onPush(Category.VIDEOS.name, Tool.CATEGORY) },
            CatTile("Audio", Icons.Default.GraphicEq, Color(0xFF5A5F6B), cnt(Category.AUDIO), artworkRes = R.drawable.home3d_audio) { onPush(Category.AUDIO.name, Tool.CATEGORY) },
            CatTile("Documents", Icons.Default.Description, Color(0xFFF5B82E), cnt(Category.DOCUMENTS), artworkRes = R.drawable.home3d_documents) { onPush(Category.DOCUMENTS.name, Tool.CATEGORY) },
            CatTile("APKs", Icons.Default.Android, Color(0xFF2ECC71), cnt(Category.APKS), artworkRes = R.drawable.home3d_apks) { onPush(Category.APKS.name, Tool.CATEGORY) },
            CatTile("Archives", Icons.Default.FolderZip, Color(0xFFF2B01E), cnt(Category.ARCHIVES), artworkRes = R.drawable.home3d_archives) { onPush(Category.ARCHIVES.name, Tool.CATEGORY) },
            CatTile("Tags", Icons.AutoMirrored.Filled.Label, Color(0xFF4A90F5), TagStore.totalFiles().toString(), artworkRes = R.drawable.home3d_tags) { onTool(Tool.TAGS) },
            CatTile("Private space", Icons.Default.Shield, Color(0xFF2ECC71), num(counts["QA:Private"]), artworkRes = R.drawable.home3d_private_space) { onTool(Tool.PRIVATE) },
        )
        // One shared Liquid Glass container around the complete four-column category grid.
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(vertical = 14.dp, horizontal = 9.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cats.chunked(4).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEachIndexed { columnIndex, tile ->
                            val key = "category-${rowIndex * 4 + columnIndex}-${tile.name}"
                            CategoryTileView(tile, Modifier.weight(1f), key, glassBackdrops[key], reportGlassBounds)
                        }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        // Quick access with counts
        var allQuick by remember { mutableStateOf(false) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Quick access", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Row(Modifier.clickable { allQuick = !allQuick }, verticalAlignment = Alignment.CenterVertically) {
                Text(if (allQuick) "Less" else "All", style = MaterialTheme.typography.labelMedium, color = TextMuted)
                Icon(if (allQuick) Icons.Default.KeyboardArrowUp else Icons.Default.ChevronRight, null, tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
        fun open(target: QuickAccess.Target) {
            val f = QuickAccess.firstExisting(target)
            if (f != null) onOpen(f.absolutePath) else Toast.makeText(ctx, "${target.name} folder not found", Toast.LENGTH_SHORT).show()
        }
        fun qCount(t: QuickAccess.Target) = num(counts["QA:" + t.name])
        fun target(n: String) = QuickAccess.targets.first { it.name == n }
        val quick = listOf(
            CatTile("WhatsApp", Icons.AutoMirrored.Filled.Chat, Color(0xFF25D366), qCount(target("WhatsApp")), artworkRes = R.drawable.home3d_folder_whatsapp) { open(target("WhatsApp")) },
            CatTile("Screenshots", Icons.Default.Crop, Color(0xFF3D7BF0), qCount(target("Screenshots")), artworkRes = R.drawable.home3d_folder_screenshots) { open(target("Screenshots")) },
            CatTile("Apps", Icons.Default.Apps, Color(0xFF3D7BF0), num(counts["QA:Apps"]), artworkRes = R.drawable.home3d_apps) { onApps() },
            CatTile("Downloads", Icons.Default.Download, Color(0xFFE0A030), qCount(target("Downloads")), artworkRes = R.drawable.home3d_folder_downloads) { open(target("Downloads")) },
            CatTile("Recorder", Icons.Default.GraphicEq, Color(0xFF6B7488), qCount(target("Recorder")), artworkRes = R.drawable.home3d_folder_recorder) { open(target("Recorder")) },
            CatTile("Bluetooth", Icons.Default.Bluetooth, Color(0xFF3D7BF0), qCount(target("Bluetooth")), artworkRes = R.drawable.home3d_bluetooth) { open(target("Bluetooth")) }
        )
        val folders = listOf(
            "DCIM" to Environment.DIRECTORY_DCIM, "Documents" to Environment.DIRECTORY_DOCUMENTS, "Music" to Environment.DIRECTORY_MUSIC,
            "Pictures" to Environment.DIRECTORY_PICTURES, "Movies" to Environment.DIRECTORY_MOVIES
        ).map { (n, d) ->
            val folder = Environment.getExternalStoragePublicDirectory(d)
            CatTile(n, Icons.Default.Folder, Color(0xFFE0A030), "", folder.absolutePath, when (n) { "DCIM" -> R.drawable.kayx_extra_dcim; "Documents" -> R.drawable.kayx_extra_documents_folder; "Music" -> R.drawable.kayx_extra_music; "Pictures" -> R.drawable.kayx_extra_pictures; else -> R.drawable.kayx_extra_movies }) { folder.mkdirs(); onOpen(folder.absolutePath) }
        }
        // One shared Liquid Glass container around Quick Access; shortcuts remain three columns.
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(vertical = 14.dp, horizontal = 9.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                (if (allQuick) quick + folders else quick).chunked(3).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEachIndexed { columnIndex, tile ->
                            val key = "quick-${rowIndex * 3 + columnIndex}-${tile.name}"
                            CategoryTileView(tile, Modifier.weight(1f), key, glassBackdrops[key], reportGlassBounds)
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }

        // Storage and services section follows the category and quick-access cards.
        Text("Storage and services", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = TextMuted)
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(horizontal = 15.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                StorageRow("Root directory", Icons.Default.Folder, Color(0xFFFFC928), "/") { onOpen("/") }
                HorizontalDivider(color = Fg.copy(.08f))
                Row(Modifier.fillMaxWidth().clickable { onTool(Tool.FTP) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.SwapHoriz, Color(0xFF35A9F5), size = 52.dp, contentDescription = "Cross-device services")
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Cross-device services", style = MaterialTheme.typography.titleSmall)
                        Text("FTP and network file transfer", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = TextMuted)
                }
                HorizontalDivider(color = Fg.copy(.08f))
                Row(Modifier.fillMaxWidth().clickable { onTool(Tool.RECYCLE) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.DeleteOutline, Color(0xFFFF735F), size = 52.dp, contentDescription = "Recently deleted")
                    Spacer(Modifier.width(14.dp))
                    Text("Recently deleted", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Icon(Icons.Default.ChevronRight, null, tint = TextMuted)
                }
            }
        }

        // Recent files
        val recent by produceState(emptyList<RecentFiles.Item>(), ctx) { value = withContext(Dispatchers.IO) { RecentFiles.query(ctx) } }
        if (recent.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Recent", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("${recent.size} items", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    recent.forEachIndexed { index, r ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { File(r.path).parent?.let(onOpen) }
                                .padding(horizontal = 5.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(42.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                com.kayx.manager.ui.Icon3D(
                                    Icons.Default.Description,
                                    Accent,
                                    size = 34.dp,
                                    contentDescription = "Recent file"
                                )
                            }
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    formatBytes(r.size) + "  ·  " + android.text.format.DateUtils.getRelativeTimeSpanString(r.modifiedMs, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS),
                                    style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1
                                )
                            }
                            Icon(Icons.Default.ChevronRight, null, tint = TextMuted.copy(alpha = .72f), modifier = Modifier.size(18.dp))
                        }
                        if (index < recent.lastIndex) {
                            HorizontalDivider(
                                Modifier.padding(start = 56.dp),
                                color = Fg.copy(alpha = .07f)
                            )
                        }
                    }
                }
            }
        }

    }
}

@Composable
private fun QuickTile(name: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    GlassCard(modifier, shape = RoundedCornerShape(18.dp), onClick = onClick) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(21.dp))
            Spacer(Modifier.width(10.dp))
            Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
    }
}

private data class CatTile(val name: String, val icon: ImageVector, val color: Color, val count: String, val folderPath: String? = null, val artworkRes: Int? = null, val onClick: () -> Unit)

private val HOME_TILE_ICON_SIZE = 54.dp

@Composable
private fun CategoryTileView(
    t: CatTile,
    modifier: Modifier,
    backdropKey: String,
    backdrop: Bitmap?,
    onBackdropBounds: (String, ComposeRect?) -> Unit
) {
    DisposableEffect(backdropKey) {
        onDispose { onBackdropBounds(backdropKey, null) }
    }
    val tileInteraction = remember { MutableInteractionSource() }
    val tilePressed by tileInteraction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (tilePressed) .96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "home-icon-press"
    )
    Column(
        modifier = modifier
            .height(104.dp)
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clickable(interactionSource = tileInteraction, indication = null, onClick = t.onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (SettingsStore.icons3d && t.artworkRes != null) {
            KayXLiquidGlassIcon(
                kind = t.name,
                tint = t.color,
                size = HOME_TILE_ICON_SIZE,
                dark = com.kayx.manager.ui.theme.LocalPalette.current.dark,
                amoled = com.kayx.manager.ui.theme.LocalPalette.current.amoled,
                backdrop = backdrop,
                artworkRes = t.artworkRes,
                modifier = Modifier.onGloballyPositioned { coordinates ->
                    onBackdropBounds(backdropKey, coordinates.boundsInWindow())
                }
            )
        } else if (SettingsStore.icons3d) {
            com.kayx.manager.ui.Icon3D(
                icon = t.icon,
                color = t.color,
                size = HOME_TILE_ICON_SIZE,
                contentDescription = t.name,
                pressed = tilePressed
            )
        } else {
            Icon(
                imageVector = t.icon,
                contentDescription = t.name,
                tint = t.color,
                modifier = Modifier.size(32.dp)
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            t.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (t.count.isNotEmpty()) {
            Text(t.count, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1)
        }
    }
}

@Composable
private fun StorageRow(title: String, icon: ImageVector, iconColor: Color, path: String, onClick: () -> Unit) {
    val stat = remember(path) { runCatching { StatFs(path) }.getOrNull() }
    val total = stat?.totalBytes ?: 0L
    val avail = stat?.availableBytes ?: 0L
    val used = (total - avail).coerceAtLeast(0L)
    val frac = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f
    val animatedFrac by animateFloatAsState(
        targetValue = frac,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "kayx-storage-usage"
    )
    val interaction = remember(path) { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) .985f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "kayx-storage-row-press"
    )
    val systemRoot = path == "/" // read-only system partition: free space is always 0, so a usage bar would be misleading
    Row(
        Modifier.fillMaxWidth()
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.kayx.manager.ui.Icon3D(icon, iconColor, size = 52.dp, contentDescription = title, pressed = pressed)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!systemRoot) Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator({ animatedFrac }, Modifier.weight(1f).height(5.dp), color = Accent, trackColor = Fg.copy(.18f))
                Text("  ${(frac * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = Accent)
            }
            Text(
                if (systemRoot) "${formatBytes(total)} system partition  ·  read-only" else "${formatBytes(used)} used, ${formatBytes(avail)} available",
                style = MaterialTheme.typography.labelSmall, color = TextMuted
            )
        }
    }
}


@Composable
private fun DeviceStorageSnapshot(path: String, onClick: () -> Unit) {
    val snapshot = remember(path) {
        runCatching {
            val fs = StatFs(path)
            val total = fs.totalBytes.coerceAtLeast(0L)
            val free = fs.availableBytes.coerceIn(0L, total)
            Triple(total, free, (total - free).coerceAtLeast(0L))
        }.getOrNull()
    }
    val palette = com.kayx.manager.ui.theme.LocalPalette.current
    val animatedFraction = snapshot?.let { animateFloatAsState((it.third.toFloat() / it.first.coerceAtLeast(1L)).coerceIn(0f, 1f), animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), label = "kayx-home-storage-meter").value } ?: 0f
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), tint = Accent.copy(alpha = if (palette.dark) .15f else .09f), onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).background(Color(0xFF9B75FF).copy(.16f), RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Storage, Color(0xFFB995FF), size = 28.dp, contentDescription = "Device storage")
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Device storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Internal shared storage", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Icon(Icons.Default.ChevronRight, null, tint = Accent)
            }
            if (snapshot == null || snapshot.first <= 0L) {
                Text("Storage details unavailable", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                val (total, free, used) = snapshot
                val fraction = (used.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(formatBytes(free), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(7.dp))
                    Text("free of ${formatBytes(total)}", style = MaterialTheme.typography.bodySmall, color = TextMuted, modifier = Modifier.padding(bottom = 4.dp))
                    Spacer(Modifier.weight(1f))
                    Text("${(fraction * 100).toInt()}% used", style = MaterialTheme.typography.labelMedium, color = Accent, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 4.dp))
                }
                LinearProgressIndicator(progress = { animatedFraction }, modifier = Modifier.fillMaxWidth().height(9.dp), color = Accent, trackColor = Fg.copy(alpha = .14f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).background(Accent, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text("${formatBytes(used)} used", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).background(Color(0xFF67CFAE), CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text("${formatBytes(free)} available", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
