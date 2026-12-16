package com.kayx.manager

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kayx.manager.data.storage.PrivateSpace
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.domain.model.Tool
import com.kayx.manager.feature.filebrowser.FileBrowserScreen
import com.kayx.manager.feature.tools.*
import com.kayx.manager.feature.home.HomeScreen
import com.kayx.manager.feature.settings.SettingsScreen
import com.kayx.manager.ui.theme.isKayXDark
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.glass.glassBackground
import com.kayx.manager.ui.theme.KayXTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ToolStackSaver = listSaver<List<Pair<String, Tool>>, String>(
    save = { list -> list.map { "${it.second.name}|${it.first}" } },
    restore = { saved -> saved.mapNotNull { v -> runCatching { v.substringAfter('|') to Tool.valueOf(v.substringBefore('|')) }.getOrNull() } }
)

class MainActivity : ComponentActivity() {
    private val granted = mutableStateOf(false)
    private val privateNeedsUnlock = mutableStateOf(false)
    private val privateSessionActive = mutableStateOf(false)
    private val selectedSafTree = mutableStateOf<String?>(null)
    private val PRIVATE_SESSION_STATE = "kayx_private_session_active"
    private val ACTIVE_SAF_TREE_STATE = "kayx_active_saf_tree"
    private val legacyPerm = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted.value = hasAccess() }
    private val safTree = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null && com.kayx.manager.data.filesystem.SafRepository.persistTreePermission(this, uri)) {
            selectedSafTree.value = uri.toString()
        }
    }

    private fun hasAccess() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
    else ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    private fun requestAccess() {
        if (Build.VERSION.SDK_INT >= 30)
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        else legacyPerm.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    private fun requestSafTree() { safTree.launch(null) }

    override fun onResume() {
        super.onResume()
        granted.value = hasAccess()
        // Retention is enforced whenever the app returns to foreground; failures are retried next resume.
        Thread({ com.kayx.manager.data.filesystem.RecycleBin.purgeExpired() }, "kayx-recycle-retention")
            .apply { isDaemon = true; start() }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Release cached previews when Android signals background or memory pressure.
        com.kayx.manager.ui.Thumbs.trimMemory(level)
    }

    override fun onStop() {
        if (privateSessionActive.value && PrivateSpace.isUnlocked()) {
            // Require a fresh PIN immediately; vault persistence and plaintext cleanup run off the main thread.
            privateNeedsUnlock.value = true
            Thread({ PrivateSpace.lock(this@MainActivity) }, "kayx-private-vault-lock")
                .apply { isDaemon = true; start() }
        }
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(PRIVATE_SESSION_STATE, privateSessionActive.value || privateNeedsUnlock.value)
        outState.putString(ACTIVE_SAF_TREE_STATE, selectedSafTree.value)
        super.onSaveInstanceState(outState)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState?.getBoolean(PRIVATE_SESSION_STATE) == true) {
            privateSessionActive.value = true
            privateNeedsUnlock.value = true
        }
        val restoredSafTree = savedInstanceState?.getString(ACTIVE_SAF_TREE_STATE)
        val shortcutPath = intent?.getStringExtra("path")
        val isFreshLaunch = savedInstanceState == null
        enableEdgeToEdge()
        setContent {
            // Keep status/navigation bar icons readable in Light vs Dark/AMOLED.
            val dark = isKayXDark()
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose { }
            }
            KayXTheme {
                // Saveable so rotation / dark-mode / font-scale changes don't drop the user back to Home.
                var showSettings by rememberSaveable { mutableStateOf(false) }
                val safTree by selectedSafTree
                var path by rememberSaveable { mutableStateOf<String?>(null) }
                LaunchedEffect(shortcutPath, restoredSafTree) {
                    val resolved = withContext(Dispatchers.IO) {
                        val persistedTrees = com.kayx.manager.data.filesystem.SafRepository.persistedTrees(this@MainActivity)
                        val validSafTree = restoredSafTree?.let { saved ->
                            persistedTrees.firstOrNull { it.toString() == saved }?.toString()
                        }
                        val shortcut = shortcutPath?.let { java.io.File(it) }?.takeIf { it.exists() }
                        val shortcutDirectory = shortcut?.let { if (it.isDirectory) it.absolutePath else it.parent }
                        val savedPath = if (shortcutDirectory == null) SettingsStore.browserPath.takeIf { saved ->
                            saved.isNotBlank() && (
                                java.io.File(saved).isDirectory ||
                                    runCatching {
                                        val saf = com.kayx.manager.data.filesystem.StorageLocation.fromStableKey(saved)
                                            as? com.kayx.manager.data.filesystem.StorageLocation.Saf
                                        saf != null && persistedTrees.contains(android.net.Uri.parse(saf.treeUri))
                                    }.getOrDefault(false)
                                )
                        } else null
                        Triple(validSafTree, shortcut?.takeIf { it.isFile }, shortcutDirectory ?: savedPath)
                    }
                    selectedSafTree.value = resolved.first
                    // Preserve a path restored by rememberSaveable (for example after rotation).
                    if (path == null) resolved.third?.let { path = it }
                    val launchFile = resolved.second
                    if (isFreshLaunch && launchFile != null) {
                        com.kayx.manager.data.filesystem.ExternalOps.openWith(this@MainActivity, launchFile)
                    }
                }
                var stack by rememberSaveable(stateSaver = ToolStackSaver) { mutableStateOf(listOf<Pair<String, Tool>>()) }
                // Fallback Back handling for destinations that do not own an internal BackHandler.
                // Screen-level handlers (editors, browsers, dialogs) remain higher priority.
                BackHandler(enabled = stack.isNotEmpty()) {
                    stack = stack.dropLast(1)
                }
                val push = { f: String, k: Tool -> stack = stack + (f to k) }
                if (!granted.value && safTree == null) Box(Modifier.fillMaxSize().glassBackground().padding(24.dp), Alignment.Center) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Storage access needed", style = MaterialTheme.typography.titleLarge)
                            Text("Android requires a separate All files access switch. Tap Grant access, choose KayX, and enable Allow access to manage all files. Return here when finished. Android still protects other apps’ private folders and system areas.")
                            Button(::requestAccess) { Text("Grant all-files access") }
                            OutlinedButton(::requestSafTree) { Text("Choose SD card / SAF folder") }
                        }
                    }
                } else {
                    val p = path
                    val t = stack.lastOrNull()
                    if (privateNeedsUnlock.value) {
                        com.kayx.manager.feature.storage.PrivateSpaceScreen(
                            onBack = { privateNeedsUnlock.value = false; privateSessionActive.value = false; path = null },
                            onUnlocked = { dir -> privateNeedsUnlock.value = false; privateSessionActive.value = true; path = dir }
                        )
                    } else if (t != null) {
                        val close = { stack = stack.dropLast(1) }
                        when (t.second) {
                            Tool.TEXT -> TextEditorPro(t.first, close, push)
                            Tool.HEX -> com.kayx.manager.feature.tools.HexEditorScreen(t.first, close)
                            Tool.IMAGE -> ImageViewerScreen(t.first, close)
                            Tool.ZIP -> ZipScreen(t.first, close, push)
                            Tool.CHECKSUM -> ChecksumScreen(t.first, close)
                            Tool.APK -> ApkInspectorScreen(t.first, close) { push(t.first, Tool.DEX) }
                            Tool.DEX -> DexInspectorScreen(t.first, close)
                            Tool.COMPARE -> { val ps = t.first.split('\u001f'); FileComparisonScreen(ps[0], ps.getOrElse(1) { ps[0] }, close) }
                            Tool.HTML -> HtmlPreviewScreen(t.first, close)
                            Tool.ZIPTEXT -> ZipEntryEditorScreen(t.first, close)
                            Tool.AXML -> AxmlViewerScreen(t.first, close)
                            Tool.APPS -> com.kayx.manager.feature.apps.AppManagerScreen(close) { push(it, Tool.APK) }
                            Tool.AUDIO -> AudioPlayerScreen(t.first, close)
                            Tool.VIDEO -> VideoPlayerScreen(t.first, close)
                            Tool.STREAM -> StreamPlayerScreen(close)
                            Tool.FONT -> FontViewerScreen(t.first, close)
                            Tool.RECYCLE -> RecycleBinScreen(close)
                            Tool.TERMINAL -> TerminalScreen(t.first, close)
                            Tool.SIGNKEY -> SigningKeyScreen(close)
                            Tool.SMALI -> SmaliRefScreen(close)
                            Tool.CATEGORY -> com.kayx.manager.feature.storage.CategoryScreen(t.first, close) { f, k -> push(f, k) }
                            Tool.TAGS -> com.kayx.manager.feature.storage.TagsScreen(close) { f, k -> push(f, k) }
                            Tool.PRIVATE -> com.kayx.manager.feature.storage.PrivateSpaceScreen(close) { dir ->
                                stack = stack.dropLast(1)
                                privateSessionActive.value = true
                                path = dir
                            }
                            Tool.CLEANUP -> com.kayx.manager.feature.storage.CleanupScreen(close) { f, k -> push(f, k) }
                            Tool.INVENTORY -> com.kayx.manager.feature.storage.StorageInventoryScreen(close)
                            Tool.TRANSFERS -> com.kayx.manager.feature.storage.TransferHistoryScreen(close)
                            Tool.ARSC -> ArscViewerScreen(t.first, close)
                            Tool.FTP -> NetworkStorageScreen(close)
                            Tool.CLOUD -> com.kayx.manager.feature.storage.CloudStorageScreen(close)
                            Tool.WIFI_SHARE -> {
                                if (t.first.isBlank()) WifiShareScreen(emptyList(), close)
                                else WifiShareScreen(t.first.split('\u001f').filter { it.isNotBlank() }.map { java.io.File(it) }, close)
                            }
                            Tool.ROOT -> RootExplorerScreen(close)
                        }
                    } else if (safTree != null) {
                        com.kayx.manager.feature.storage.SafBrowserScreen(android.net.Uri.parse(safTree), onBack = { selectedSafTree.value = null })
                    } else if (showSettings) {
                        SettingsScreen(
                            storageGranted = granted.value,
                            onManageStorage = ::requestAccess,
                            onBack = { showSettings = false },
                            onOpenSaf = { selectedSafTree.value = it.toString() },
                            onOpenCloudStorage = { showSettings = false; push("", Tool.CLOUD) }
                        )
                    } else if (p != null) {
                        FileBrowserScreen(p, onExit = {
                            if (privateSessionActive.value && PrivateSpace.isUnlocked()) {
                                Thread({ PrivateSpace.lock(this@MainActivity) }, "kayx-private-vault-exit-lock")
                                    .apply { isDaemon = true; start() }
                            }
                            privateSessionActive.value = false
                            path = null
                        }, onOpenFile = { f, k -> push(f, k) }, onSettings = { showSettings = true })
                    } else com.kayx.manager.feature.main.MainShell(
                        storageGranted = granted.value, onManageStorage = ::requestAccess,
                        onOpen = { path = it },
                        onPush = { a, b -> push(a, b) },
                        onOpenExternal = { filePath -> com.kayx.manager.data.filesystem.ExternalOps.openWith(this, java.io.File(filePath)) }
                    )
                }
            }
        }
    }
}
