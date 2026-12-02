package com.kayx.manager.feature.home

import com.kayx.manager.R
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Send
import com.kayx.manager.ui.theme.Fg

import android.os.Environment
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
        Modifier.fillMaxSize().statusBarsPadding()
            .navigationBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        // KayX Crystal dashboard header and live device snapshot.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).background(
                    Brush.linearGradient(listOf(Color(0xFFB56CFF), Color(0xFF5420C8), Color(0xFF211044))),
                    RoundedCornerShape(15.dp)
                ).border(1.dp, Color.White.copy(.42f), RoundedCornerShape(15.dp)),
                contentAlignment = Alignment.Center
            ) { Text("K", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black) }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("KayX", fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-.7).sp)
                Text("Powerful  •  Smart  •  Secure", color = TextMuted, style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = onSettings) {
                com.kayx.manager.ui.Icon3D(Icons.Default.Settings, Color(0xFFB58BFF), size = 29.dp, contentDescription = "Settings")
            }
        }
        GlassCard(
            Modifier.fillMaxWidth().heightIn(min = 142.dp),
            shape = RoundedCornerShape(27.dp),
            tint = Color(0xFF8B4DFF)
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 20.dp)) {
                Box(Modifier.align(Alignment.CenterEnd).size(112.dp).background(
                    Brush.radialGradient(listOf(Color(0xFF9D55FF).copy(.42f), Color(0xFF5520A5).copy(.08f), Color.Transparent)),
                    CircleShape
                ))
                Column(Modifier.align(Alignment.CenterStart), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("Welcome to KayX", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Your files. Your control.", color = TextMuted, style = MaterialTheme.typography.bodyMedium)
                    Text("Explore your device with confidence", color = Fg.copy(.72f), style = MaterialTheme.typography.labelSmall)
                }
                Text("K", Modifier.align(Alignment.CenterEnd).padding(end = 18.dp), color = Color(0xFFB98AFF), fontSize = 76.sp, fontWeight = FontWeight.Black)
            }
        }
        // Reference-matched search toolbar with quick scan and settings actions.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassCard(
                Modifier.weight(1f).height(54.dp),
                shape = RoundedCornerShape(30.dp),
                onClick = onSearch
            ) {
                Row(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Search, null, tint = TextMuted, modifier = Modifier.size(23.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Search anything...", Modifier.weight(1f), color = TextMuted, style = MaterialTheme.typography.bodyLarge)
                }
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = { showQrScanner = true }) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.QrCodeScanner, Accent, size = 34.dp, contentDescription = "Scan QR code")
                }
            }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                IconButton(onClick = onSettings) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Settings, Accent, size = 34.dp, contentDescription = "Settings")
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            CrystalActionTile("Clean up", Icons.Default.CleaningServices, Modifier.weight(1f)) { onTool(Tool.CLEANUP) }
            CrystalActionTile("Private", Icons.Default.Shield, Modifier.weight(1f)) { onTool(Tool.PRIVATE) }
            CrystalActionTile("Apps", Icons.Default.Apps, Modifier.weight(1f)) { onApps() }
            CrystalActionTile("Network", Icons.Default.Dns, Modifier.weight(1f)) { onTool(Tool.FTP) }
        }
        DeviceStorageSnapshot(root.absolutePath)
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
            CatTile("Images", Icons.Default.Image, Color(0xFF4A90F5), cnt(Category.IMAGES), artworkRes = R.drawable.kayx_extra_pictures) { onPush(Category.IMAGES.name, Tool.CATEGORY) },
            CatTile("Videos", Icons.Default.PlayArrow, Color(0xFFEF5B6B), cnt(Category.VIDEOS), artworkRes = R.drawable.home3d_videos) { onPush(Category.VIDEOS.name, Tool.CATEGORY) },
            CatTile("Audio", Icons.Default.GraphicEq, Color(0xFF5A5F6B), cnt(Category.AUDIO), artworkRes = R.drawable.kayx_extra_music) { onPush(Category.AUDIO.name, Tool.CATEGORY) },
            CatTile("Documents", Icons.Default.Description, Color(0xFFF5B82E), cnt(Category.DOCUMENTS), artworkRes = R.drawable.kayx_extra_documents_folder) { onPush(Category.DOCUMENTS.name, Tool.CATEGORY) },
            CatTile("APKs", Icons.Default.Android, Color(0xFF2ECC71), cnt(Category.APKS), artworkRes = R.drawable.home3d_apks) { onPush(Category.APKS.name, Tool.CATEGORY) },
            CatTile("Archives", Icons.Default.FolderZip, Color(0xFFF2B01E), cnt(Category.ARCHIVES), artworkRes = R.drawable.home3d_archives) { onPush(Category.ARCHIVES.name, Tool.CATEGORY) },
            CatTile("Tags", Icons.AutoMirrored.Filled.Label, Color(0xFF4A90F5), TagStore.totalFiles().toString(), artworkRes = R.drawable.home3d_tags) { onTool(Tool.TAGS) },
            CatTile("Private space", Icons.Default.Shield, Color(0xFF2ECC71), num(counts["QA:Private"]), artworkRes = R.drawable.home3d_private_space) { onTool(Tool.PRIVATE) },
        )
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(vertical = 14.dp, horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                cats.chunked(4).forEach { row -> Row(Modifier.fillMaxWidth()) { row.forEach { CategoryTileView(it, Modifier.weight(1f)) }; repeat(4 - row.size) { Spacer(Modifier.weight(1f)) } } }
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
            CatTile("WhatsApp", Icons.AutoMirrored.Filled.Chat, Color(0xFF25D366), qCount(target("WhatsApp")), artworkRes = R.drawable.kayx_extra_whatsapp) { open(target("WhatsApp")) },
            CatTile("Screenshots", Icons.Default.Crop, Color(0xFF3D7BF0), qCount(target("Screenshots")), artworkRes = R.drawable.kayx_extra_screenshots) { open(target("Screenshots")) },
            CatTile("Apps", Icons.Default.Apps, Color(0xFF3D7BF0), num(counts["QA:Apps"]), artworkRes = R.drawable.home3d_apps) { onApps() },
            CatTile("Downloads", Icons.Default.Download, Color(0xFFE0A030), qCount(target("Downloads")), artworkRes = R.drawable.kayx_extra_downloads) { open(target("Downloads")) },
            CatTile("Recorder", Icons.Default.GraphicEq, Color(0xFF6B7488), qCount(target("Recorder")), artworkRes = R.drawable.kayx_extra_recorder) { open(target("Recorder")) },
            CatTile("Bluetooth", Icons.Default.Bluetooth, Color(0xFF3D7BF0), qCount(target("Bluetooth")), artworkRes = R.drawable.home3d_bluetooth) { open(target("Bluetooth")) }
        )
        val folders = listOf(
            "DCIM" to Environment.DIRECTORY_DCIM, "Documents" to Environment.DIRECTORY_DOCUMENTS, "Music" to Environment.DIRECTORY_MUSIC,
            "Pictures" to Environment.DIRECTORY_PICTURES, "Movies" to Environment.DIRECTORY_MOVIES
        ).map { (n, d) ->
            val folder = Environment.getExternalStoragePublicDirectory(d)
            CatTile(n, Icons.Default.Folder, Color(0xFFE0A030), "", folder.absolutePath, when (n) { "DCIM" -> R.drawable.kayx_extra_dcim; "Documents" -> R.drawable.kayx_extra_documents_folder; "Music" -> R.drawable.kayx_extra_music; "Pictures" -> R.drawable.kayx_extra_pictures; else -> R.drawable.kayx_extra_movies }) { folder.mkdirs(); onOpen(folder.absolutePath) }
        }
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(vertical = 14.dp, horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                (if (allQuick) quick + folders else quick).chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth()) { row.forEach { CategoryTileView(it, Modifier.weight(1f)) }; repeat(4 - row.size) { Spacer(Modifier.weight(1f)) } }
                }
            }
        }

        // Storage and services section follows the category and quick-access cards.
        Text("Storage and services", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = TextMuted)
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(horizontal = 15.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                StorageRow("Phone storage", Icons.Default.PieChart, Accent, root.absolutePath) { onOpen(root.absolutePath) }
                HorizontalDivider(color = Fg.copy(.08f))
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
            Text("Recent", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(vertical = 4.dp)) {
                    recent.forEach { r ->
                        Row(
                            Modifier.fillMaxWidth().clickable { File(r.path).parent?.let(onOpen) }.padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Description, null, tint = Accent, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(r.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    formatBytes(r.size) + "  ·  " + android.text.format.DateUtils.getRelativeTimeSpanString(r.modifiedMs, System.currentTimeMillis(), android.text.format.DateUtils.MINUTE_IN_MILLIS),
                                    style = MaterialTheme.typography.labelSmall, color = TextMuted
                                )
                            }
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

private val HOME_TILE_ICON_SIZE = 56.dp

@Composable
private fun CategoryTileView(t: CatTile, modifier: Modifier) {
    val interaction = remember(t.name) { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) .955f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "kayx-tile-scale"
    )
    val tiltX by animateFloatAsState(
        targetValue = if (pressed) 2.2f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "kayx-tile-tilt-x"
    )
    val tiltY by animateFloatAsState(
        targetValue = if (pressed) -2.2f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "kayx-tile-tilt-y"
    )
    val density = LocalDensity.current.density
    val shape = RoundedCornerShape(19.dp)
    val outline = Brush.linearGradient(
        listOf(t.color.copy(alpha = if (pressed) .72f else .34f), Color.White.copy(alpha = .42f), t.color.copy(alpha = .16f))
    )
    Box(
        modifier.padding(horizontal = 3.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                rotationX = tiltX
                rotationY = tiltY
                cameraDistance = 28f * density
                shadowElevation = if (pressed) 2.dp.toPx() else 5.dp.toPx()
                this.shape = shape
                clip = true
            }
            .background(
                Brush.linearGradient(
                    listOf(
                        t.color.copy(alpha = if (pressed) .25f else .17f),
                        MaterialTheme.colorScheme.surface.copy(alpha = .94f),
                        t.color.copy(alpha = .075f)
                    )
                ),
                shape
            )
            .border(1.dp, outline, shape)
            .clickable(interactionSource = interaction, indication = null, onClick = t.onClick)
            .padding(horizontal = 2.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            com.kayx.manager.ui.Icon3D(
                t.icon,
                t.color,
                size = 45.dp,
                contentDescription = t.name
            )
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
        com.kayx.manager.ui.Icon3D(icon, iconColor, size = 52.dp, contentDescription = title)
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
private fun CrystalActionTile(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(modifier.height(104.dp), shape = RoundedCornerShape(21.dp), tint = Color(0xFF8D50F5), onClick = onClick) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            com.kayx.manager.ui.Icon3D(icon, Color(0xFFB78AFF), size = 34.dp, contentDescription = title)
            Text(title, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun DeviceStorageSnapshot(path: String) {
    val snapshot = remember(path) {
        runCatching {
            val fs = StatFs(path)
            val total = fs.totalBytes.coerceAtLeast(0L)
            val free = fs.availableBytes.coerceIn(0L, total)
            Triple(total, free, (total - free).coerceAtLeast(0L))
        }.getOrNull()
    }
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), tint = Color(0xFF6F43CF)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.kayx.manager.ui.Icon3D(Icons.Default.PieChart, Color(0xFFB78AFF), size = 27.dp, contentDescription = "Storage")
                Spacer(Modifier.width(9.dp))
                Text("Device storage", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("LIVE", color = Color(0xFFBFA4FF), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
            if (snapshot == null || snapshot.first <= 0L) {
                Text("Storage details unavailable", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                val (total, free, used) = snapshot
                val fraction = (used.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = Color(0xFFB66CFF),
                    trackColor = Color.White.copy(.12f)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text(formatBytes(used), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Used", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(formatBytes(free), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Available", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text("${formatBytes(total)} total  ·  ${(fraction * 100).toInt()}% used", color = TextMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
