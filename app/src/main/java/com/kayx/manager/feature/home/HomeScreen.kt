package com.kayx.manager.feature.home


import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Send
import com.kayx.manager.ui.theme.Fg

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.text.style.TextOverflow
import com.kayx.manager.data.filesystem.RecentFiles
import com.kayx.manager.data.settings.SettingsStore
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(onSettings: () -> Unit, onApps: () -> Unit = {}, onTool: (Tool) -> Unit = {}, onPush: (String, Tool) -> Unit = { _, _ -> }, onOpen: (String) -> Unit, onSearch: () -> Unit = {}) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val homeScope = rememberCoroutineScope()
    val root = Environment.getExternalStorageDirectory()
    val hasCameraHardware = remember(ctx) { ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    var showQrScanner by remember { mutableStateOf(false) }
    var recentFilesExpanded by rememberSaveable { mutableStateOf(false) }
    var cameraPermissionRequested by remember { mutableStateOf(false) }
    var hasCameraPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var scannerView by remember { mutableStateOf<DecoratedBarcodeView?>(null) }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPermission = granted
        if (!granted) Toast.makeText(ctx, "Camera permission is required to scan codes", Toast.LENGTH_LONG).show()
    }

    // The camera must be paused whenever the Activity leaves the foreground.
    DisposableEffect(lifecycleOwner, showQrScanner, hasCameraPermission, scannerView) {
        val view = scannerView
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    hasCameraPermission = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                    if (showQrScanner && hasCameraPermission) view?.resume()
                }
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> view?.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (showQrScanner && hasCameraPermission && view != null &&
            lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) {
            view.resume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            view?.pause()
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
                    if (!hasCameraHardware) {
                        Icon(Icons.Default.NoPhotography, contentDescription = null, tint = TextMuted, modifier = Modifier.size(44.dp))
                        Text("This device does not have a camera available for scanning.", color = TextMuted, textAlign = TextAlign.Center)
                    } else if (hasCameraPermission) {
                        AndroidView(
                            modifier = Modifier.fillMaxWidth().height(300.dp),
                            factory = { viewContext ->
                                DecoratedBarcodeView(viewContext).apply {
                                    decodeSingle(object : BarcodeCallback {
                                        override fun barcodeResult(result: com.journeyapps.barcodescanner.BarcodeResult?) {
                                            val scanned = result?.text?.takeIf { it.isNotBlank() } ?: return
                                            post {
                                                val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Scanned code", scanned))
                                                Toast.makeText(ctx, "Scanned content copied", Toast.LENGTH_SHORT).show()
                                                showQrScanner = false
                                            }
                                        }
                                        override fun possibleResultPoints(points: List<com.google.zxing.ResultPoint>?) = Unit
                                    })
                                    scannerView = this
                                }
                            },
                            onRelease = { view ->
                                view.pause()
                                if (scannerView === view) scannerView = null
                            }
                        )
                        Text("Point your camera at a QR code or barcode", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    } else {
                        Icon(Icons.Default.NoPhotography, contentDescription = null, tint = TextMuted, modifier = Modifier.size(44.dp))
                        Text(
                            "KayX needs camera access to scan QR codes and barcodes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMuted,
                            textAlign = TextAlign.Center
                        )
                        Button(onClick = {
                            cameraPermissionRequested = true
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }) {
                            Text(if (cameraPermissionRequested) "Try camera permission again" else "Allow camera access")
                        }
                        if (cameraPermissionRequested) {
                            TextButton(onClick = {
                                val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = android.net.Uri.fromParts("package", ctx.packageName, null)
                                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                ctx.startActivity(intent)
                            }) {
                                Text("Open app settings")
                            }
                        }
                    }
                }
            }
        }
    }

    Column(
        Modifier.fillMaxSize()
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
            Box(Modifier.size(52.dp).clickable(role = Role.Button) {
                showQrScanner = true
                if (hasCameraHardware && !hasCameraPermission) {
                    cameraPermissionRequested = true
                    cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
            }, contentAlignment = Alignment.Center) {
                com.kayx.manager.ui.Icon3D(Icons.Default.QrCodeScanner, Accent, size = 52.dp, contentDescription = "Scan QR code")
            }
            Spacer(Modifier.width(9.dp))
            Box(Modifier.size(52.dp).clickable(onClick = onSettings), contentAlignment = Alignment.Center) {
                com.kayx.manager.ui.Icon3D(Icons.Default.Settings, Accent, size = 52.dp, contentDescription = "Settings")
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
            CatTile("Images", Icons.Default.Image, Color(0xFF4A90F5), cnt(Category.IMAGES)) { onPush(Category.IMAGES.name, Tool.CATEGORY) },
            CatTile("Videos", Icons.Default.PlayArrow, Color(0xFFEF5B6B), cnt(Category.VIDEOS)) { onPush(Category.VIDEOS.name, Tool.CATEGORY) },
            CatTile("Audio", Icons.Default.GraphicEq, Color(0xFF5A5F6B), cnt(Category.AUDIO)) { onPush(Category.AUDIO.name, Tool.CATEGORY) },
            CatTile("Documents", Icons.Default.Description, Color(0xFFF5B82E), cnt(Category.DOCUMENTS)) { onPush(Category.DOCUMENTS.name, Tool.CATEGORY) },
            CatTile("APKs", Icons.Default.Android, Color(0xFF2ECC71), cnt(Category.APKS)) { onPush(Category.APKS.name, Tool.CATEGORY) },
            CatTile("Archives", Icons.Default.FolderZip, Color(0xFFF2B01E), cnt(Category.ARCHIVES)) { onPush(Category.ARCHIVES.name, Tool.CATEGORY) }
        )
        Text("File categories", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        // File types stay together; three columns give each label and icon room on phone screens.
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(vertical = 14.dp, horizontal = 9.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                cats.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { tile -> CategoryTileView(tile, Modifier.weight(1f)) }
                    }
                }
            }
        }

        // Resolve tagged paths away from composition; the observable snapshot refreshes this count.
        val tagSnapshot = TagStore.tags
        val taggedFileCount by produceState(initialValue = 0, tagSnapshot) {
            value = withContext(Dispatchers.IO) {
                tagSnapshot.values.asSequence().flatten().distinct().count { File(it).exists() }
            }
        }
        val organizeTiles = listOf(
            CatTile("Tags", Icons.AutoMirrored.Filled.Label, Color(0xFF4A90F5), taggedFileCount.toString()) { onTool(Tool.TAGS) },
            CatTile("Private space", Icons.Default.Shield, Color(0xFF2ECC71), num(counts["QA:Private"])) { onTool(Tool.PRIVATE) }
        )
        Text("Organise", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = TextMuted)
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(24.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                organizeTiles.forEach { tile -> CategoryTileView(tile, Modifier.weight(1f)) }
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
            homeScope.launch {
                val folder = withContext(Dispatchers.IO) { QuickAccess.firstExisting(target) }
                if (folder != null) onOpen(folder.absolutePath)
                else Toast.makeText(ctx, "${target.name} folder not found", Toast.LENGTH_SHORT).show()
            }
        }
        fun qCount(t: QuickAccess.Target) = num(counts["QA:" + t.name])
        fun target(n: String) = QuickAccess.targets.first { it.name == n }
        val quick = listOf(
            CatTile("WhatsApp", Icons.AutoMirrored.Filled.Chat, Color(0xFF25D366), qCount(target("WhatsApp"))) { open(target("WhatsApp")) },
            CatTile("Screenshots", Icons.Default.Crop, Color(0xFF3D7BF0), qCount(target("Screenshots"))) { open(target("Screenshots")) },
            CatTile("Apps", Icons.Default.Apps, Color(0xFF3D7BF0), num(counts["QA:Apps"])) { onApps() },
            CatTile("Downloads", Icons.Default.Download, Color(0xFFE0A030), qCount(target("Downloads"))) { open(target("Downloads")) },
            CatTile("Recorder", Icons.Default.GraphicEq, Color(0xFF6B7488), qCount(target("Recorder"))) { open(target("Recorder")) },
            CatTile("Bluetooth", Icons.Default.Bluetooth, Color(0xFF3D7BF0), qCount(target("Bluetooth"))) { open(target("Bluetooth")) }
        )
        val folders = listOf(
            "DCIM" to Environment.DIRECTORY_DCIM, "Documents" to Environment.DIRECTORY_DOCUMENTS, "Music" to Environment.DIRECTORY_MUSIC,
            "Pictures" to Environment.DIRECTORY_PICTURES, "Movies" to Environment.DIRECTORY_MOVIES
        ).map { (n, d) ->
            val folder = Environment.getExternalStoragePublicDirectory(d)
            CatTile(n, Icons.Default.Folder, Color(0xFFE0A030), "", folder.absolutePath) {
                homeScope.launch {
                    withContext(Dispatchers.IO) { folder.mkdirs() }
                    onOpen(folder.absolutePath)
                }
            }
        }
        // One shared Liquid Glass container around Quick Access; shortcuts remain three columns.
        GlassCard(Modifier.fillMaxWidth().animateContentSize(), shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(vertical = 14.dp, horizontal = 9.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                (if (allQuick) quick + folders else quick).chunked(3).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEachIndexed { columnIndex, tile ->
                            val key = "quick-${rowIndex * 3 + columnIndex}-${tile.name}"
                            CategoryTileView(tile, Modifier.weight(1f))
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
                val savedHome = SettingsStore.homePath
                val homeLocationValid by produceState(initialValue = false, savedHome, ctx) {
                    value = withContext(Dispatchers.IO) {
                        savedHome.isNotBlank() && (
                            File(savedHome).isDirectory ||
                                runCatching {
                                    val saf = com.kayx.manager.data.filesystem.StorageLocation.fromStableKey(savedHome)
                                        as? com.kayx.manager.data.filesystem.StorageLocation.Saf
                                    saf != null && com.kayx.manager.data.filesystem.SafRepository.persistedTrees(ctx)
                                        .contains(android.net.Uri.parse(saf.treeUri))
                                }.getOrDefault(false)
                        )
                    }
                }
                val homeTarget = if (homeLocationValid) savedHome else root.absolutePath
                val homeStatsPath = if (homeTarget.startsWith("/")) homeTarget else root.absolutePath
                StorageRow("Home folder", Icons.Default.Home, Color(0xFF55A8FF), homeStatsPath) { onOpen(homeTarget) }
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
                Row(Modifier.fillMaxWidth().clickable { onTool(Tool.CLOUD) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Cloud, Color(0xFF4C9BEE), size = 52.dp, contentDescription = "Cloud storage")
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Cloud storage", style = MaterialTheme.typography.titleSmall)
                        Text("Google Drive · Dropbox · WebDAV", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = TextMuted)
                }
                HorizontalDivider(color = Fg.copy(.08f))
                Row(Modifier.fillMaxWidth().clickable { onTool(Tool.WIFI_SHARE) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Wifi, Color(0xFF38A8F2), size = 52.dp, contentDescription = "Wi-Fi Share")
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Wi-Fi Share", style = MaterialTheme.typography.titleSmall)
                        Text("Send or receive files with a QR code", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = TextMuted)
                }
                HorizontalDivider(color = Fg.copy(.08f))
                Row(Modifier.fillMaxWidth().clickable { onTool(Tool.TRANSFERS) }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.SwapHoriz, Color(0xFF6C9CF8), size = 52.dp, contentDescription = "Transfer history")
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Transfer history", style = MaterialTheme.typography.titleSmall)
                        Text("Background copy and move status", style = MaterialTheme.typography.labelSmall, color = TextMuted)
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

        // Recent files stay compact until the user asks to see the full list.
        val recent by produceState(emptyList<RecentFiles.Item>(), ctx) { value = withContext(Dispatchers.IO) { RecentFiles.query(ctx) } }
        if (recent.isNotEmpty()) {
            GlassCard(
                Modifier.fillMaxWidth().animateContentSize(),
                shape = RoundedCornerShape(24.dp)
            ) {
                Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(role = Role.Button) { recentFilesExpanded = !recentFilesExpanded }
                            .padding(horizontal = 5.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Recent files", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                if (recentFilesExpanded) "${recent.size} files" else "Showing ${minOf(2, recent.size)} of ${recent.size} files",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        Icon(
                            if (recentFilesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (recentFilesExpanded) "Collapse recent files" else "Expand recent files",
                            tint = Accent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    val visibleRecent = if (recentFilesExpanded) recent else recent.take(2)
                    visibleRecent.forEachIndexed { index, r ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { File(r.path).parent?.let(onOpen) }
                                .padding(horizontal = 5.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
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
                        if (index < visibleRecent.lastIndex) {
                            HorizontalDivider(Modifier.padding(start = 56.dp), color = Fg.copy(alpha = .07f))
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

private data class CatTile(val name: String, val icon: ImageVector, val color: Color, val count: String, val folderPath: String? = null, val onClick: () -> Unit)

private val HOME_TILE_ICON_SIZE = 54.dp

@Composable
private fun CategoryTileView(
    t: CatTile,
    modifier: Modifier
) {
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
        // New native 3D icon system: one vector glyph inside one clear-glass housing.
        // Legacy raster artwork is deliberately not rendered, so embedded white pedestals
        // and duplicate underprint layers cannot reappear.
        com.kayx.manager.ui.Icon3D(
            icon = t.icon,
            color = t.color,
            size = HOME_TILE_ICON_SIZE,
            contentDescription = t.name,
            pressed = tilePressed
        )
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
    val storageStats by produceState<Pair<Long, Long>?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val stat = StatFs(path)
                stat.totalBytes to stat.availableBytes
            }.getOrNull()
        }
    }
    val total = storageStats?.first ?: 0L
    val avail = storageStats?.second ?: 0L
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
        com.kayx.manager.ui.Icon3D(
            icon = icon,
            color = iconColor,
            size = 52.dp,
            contentDescription = title,
            pressed = pressed
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!systemRoot && total > 0L) Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator({ animatedFrac }, Modifier.weight(1f).height(5.dp), color = Accent, trackColor = Fg.copy(.18f))
                Text("  ${(frac * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = Accent)
            }
            Text(
                when {
                    storageStats == null -> "Checking storage details…"
                    systemRoot -> "${formatBytes(total)} system partition  ·  read-only"
                    else -> "${formatBytes(used)} used, ${formatBytes(avail)} available"
                },
                style = MaterialTheme.typography.labelSmall, color = TextMuted
            )
        }
    }
}


@Composable
private fun DeviceStorageSnapshot(path: String, onClick: () -> Unit) {
    val snapshot by produceState<Triple<Long, Long, Long>?>(initialValue = null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val fs = StatFs(path)
                val total = fs.totalBytes.coerceAtLeast(0L)
                val free = fs.availableBytes.coerceIn(0L, total)
                Triple(total, free, (total - free).coerceAtLeast(0L))
            }.getOrNull()
        }
    }
    val animatedFraction = snapshot?.let { animateFloatAsState((it.third.toFloat() / it.first.coerceAtLeast(1L)).coerceIn(0f, 1f), animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow), label = "kayx-home-storage-meter").value } ?: 0f
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), onClick = onClick) {
        Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                com.kayx.manager.ui.Icon3D(
                    icon = Icons.Default.Storage,
                    color = Accent,
                    size = 52.dp,
                    contentDescription = "Device storage"
                )
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Device storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Internal shared storage", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                Icon(Icons.Default.ChevronRight, null, tint = Accent)
            }
            val currentSnapshot = snapshot
            if (currentSnapshot == null) {
                Text("Checking storage details…", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            } else if (currentSnapshot.first <= 0L) {
                Text("Storage details unavailable", color = TextMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                val (total, free, used) = currentSnapshot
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

