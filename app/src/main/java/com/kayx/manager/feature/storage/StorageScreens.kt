package com.kayx.manager.feature.storage
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Label

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import java.util.TimeZone
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayx.manager.data.filesystem.ExternalOps
import com.kayx.manager.data.filesystem.FileOps
import com.kayx.manager.data.filesystem.Conflict
import com.kayx.manager.data.filesystem.RecycleBin
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.data.storage.*
import com.kayx.manager.domain.model.Tool
import com.kayx.manager.feature.tools.ToolScaffold
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.ios.KayXMetricTile
import com.kayx.manager.ui.theme.Accent
import com.kayx.manager.ui.theme.Fg
import com.kayx.manager.ui.theme.TextMuted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.text.DateFormat
import java.util.Date

private val DANGER = Color(0xFFFF6B6B)

// ───────────────────────── Category / tag / cleanup file lists ─────────────────────────

private fun iconFor(c: Category?) = when (c) {
    Category.IMAGES -> Icons.Default.Image
    Category.VIDEOS -> Icons.Default.Movie
    Category.AUDIO -> Icons.Default.MusicNote
    Category.DOCUMENTS -> Icons.Default.Description
    Category.APKS -> Icons.Default.Android
    Category.ARCHIVES -> Icons.Default.Archive
    null -> Icons.AutoMirrored.Filled.InsertDriveFile
}

private val textExts = setOf("txt", "md", "json", "xml", "html", "htm", "csv", "log", "js", "css", "java", "kt", "sh", "yml", "yaml", "ini", "conf", "properties")

/** Opens [f] in the matching built-in tool, or hands it to another app. */
private fun openScanFile(ctx: Context, f: ScanFile, onOpenTool: (String, Tool) -> Unit) {
    val ext = f.name.substringAfterLast('.', "").lowercase()
    when {
        f.category == Category.IMAGES && ext != "heif" -> onOpenTool(f.path, Tool.IMAGE)
        f.category == Category.VIDEOS -> onOpenTool(f.path, Tool.VIDEO)
        f.category == Category.AUDIO -> onOpenTool(f.path, Tool.AUDIO)
        f.category == Category.APKS && ext == "apk" -> onOpenTool(f.path, Tool.APK)
        f.category == Category.ARCHIVES && ext in setOf("zip", "jar") -> onOpenTool(f.path, Tool.ZIP)
        ext in textExts -> onOpenTool(f.path, Tool.TEXT)
        else -> ExternalOps.openWith(ctx, File(f.path))
    }
}

/**
 * Generic file list used by categories, tags, large files, duplicates and old videos.
 * [permanent] skips the recycle bin so deleting really frees space (cleanup lists).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileListScreen(
    title: String, onBack: () -> Unit, onOpenTool: (String, Tool) -> Unit,
    permanent: Boolean = false, tagContext: String? = null, grid: Boolean = false, load: () -> List<ScanFile>
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var tick by remember { mutableStateOf(0) }
    var sortBy by remember { mutableStateOf(0) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var newestFirst by remember { mutableStateOf(true) }
    var gridMode by remember { mutableStateOf(grid) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var tagDialog by remember { mutableStateOf(false) }
    var transferMove by remember { mutableStateOf<Boolean?>(null) }
    var destination by remember { mutableStateOf(StorageScanner.externalRoot().absolutePath) }
    var renameTarget by remember { mutableStateOf<ScanFile?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var detailsTarget by remember { mutableStateOf<ScanFile?>(null) }
    var moreActions by remember { mutableStateOf(false) }
    val loaded by produceState<List<ScanFile>?>(null, tick) { value = withContext(Dispatchers.IO) { runCatching(load).getOrDefault(emptyList()) } }
    val list = remember(loaded, sortBy, newestFirst, query) {
        loaded?.let { source ->
            val filtered = if (query.isBlank()) source else source.filter {
                it.name.contains(query.trim(), ignoreCase = true) || it.path.contains(query.trim(), ignoreCase = true)
            }
            when (sortBy) {
                1 -> if (newestFirst) filtered.sortedByDescending { it.size } else filtered.sortedBy { it.size }
                2 -> if (newestFirst) filtered.sortedBy { it.name.lowercase() } else filtered.sortedByDescending { it.name.lowercase() }
                else -> if (newestFirst) filtered.sortedByDescending { it.modified } else filtered.sortedBy { it.modified }
            }
        }
    }
    val total = list?.sumOf { it.size } ?: 0L
    var scanned by remember { mutableStateOf(0) }
    LaunchedEffect(loaded) { while (loaded == null) { scanned = StorageScanner.progress.get(); kotlinx.coroutines.delay(300) } }
    val onTap: (ScanFile) -> Unit = { f -> val on = f.path in selected; if (selected.isNotEmpty()) selected = if (on) selected - f.path else selected + f.path else openScanFile(ctx, f, onOpenTool) }
    val onHold: (ScanFile) -> Unit = { f -> selected = if (f.path in selected) selected - f.path else selected + f.path }

    ToolScaffold(if (selected.isEmpty()) title else "${selected.size} selected", { if (selected.isNotEmpty()) { selected = emptySet() } else { onBack() } }, snack,
        actions = {
            if (selected.isEmpty()) {
                IconButton({ searchOpen = !searchOpen; if (!searchOpen) query = "" }) {
                    Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, if (searchOpen) "Close search" else "Search")
                }
                IconButton({ gridMode = !gridMode }) {
                    Icon(if (gridMode) Icons.Default.ViewList else Icons.Default.GridView, if (gridMode) "List view" else "Grid view")
                }
                IconButton({ selected = list.orEmpty().map { it.path }.toSet() }) { Icon(Icons.Default.CheckBox, "Select all") }
            } else {
                IconButton({ selected = list.orEmpty().map { it.path }.toSet() }) { Icon(Icons.Default.SelectAll, "Select all") }
                IconButton({ selected = emptySet() }) { Icon(Icons.Default.Close, "Clear selection") }
            }
        },
        bottomBar = {
            if (selected.isNotEmpty()) GlassCard(Modifier.navigationBarsPadding().padding(12.dp).fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 5.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    @Composable fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color = Fg, onClick: () -> Unit) {
                        Column(Modifier.width(62.dp).combinedClickable(onClick = onClick, onLongClick = onClick).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(21.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                    }
                    Action(Icons.Default.Share, "Share") { ExternalOps.share(ctx, selected.map(::File)) }
                    Action(Icons.Default.ContentCopy, "Copy") { destination = StorageScanner.externalRoot().absolutePath; transferMove = false }
                    Action(Icons.Default.DriveFileMove, "Move") { destination = StorageScanner.externalRoot().absolutePath; transferMove = true }
                    Action(Icons.Default.Delete, "Delete", DANGER) { confirmDelete = true }
                    Box(Modifier.width(62.dp), contentAlignment = Alignment.Center) {
                        Column(Modifier.combinedClickable(onClick = { moreActions = true }, onLongClick = { moreActions = true }).padding(vertical = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.MoreHoriz, "More")
                            Text("More", style = MaterialTheme.typography.labelSmall)
                        }
                        DropdownMenu(moreActions, { moreActions = false }) {
                            DropdownMenuItem(text = { Text("Rename") }, onClick = { moreActions = false; selected.singleOrNull()?.let { path -> renameTarget = list?.firstOrNull { it.path == path }; renameValue = File(path).name } })
                            DropdownMenuItem(text = { Text("Add tag") }, onClick = { moreActions = false; tagDialog = true })
                            if (tagContext != null) DropdownMenuItem(text = { Text("Remove from tag") }, onClick = { moreActions = false; selected.forEach { TagStore.remove(tagContext, it) }; selected = emptySet(); tick++ })
                            DropdownMenuItem(text = { Text("Details") }, onClick = { moreActions = false; detailsTarget = selected.singleOrNull()?.let { path -> list?.firstOrNull { it.path == path } } })
                            DropdownMenuItem(text = { Text("Duplicate") }, onClick = {
                                moreActions = false
                                scope.launch { val count = selected.size; val result = withContext(Dispatchers.IO) { FileOps.duplicate(selected.map(::File)) }; snack.showSnackbar(result.fold({ "Duplicated $count item(s)" }, { it.message ?: "Duplicate failed" })); selected = emptySet(); tick++ }
                            })
                            DropdownMenuItem(text = { Text("Copy path") }, onClick = { moreActions = false; ExternalOps.copyText(ctx, selected.joinToString("\n")) })
                        }
                    }
                }
            }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (searchOpen) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                    singleLine = true, placeholder = { Text("Search files and folders…") },
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Default.Close, "Clear search") } }
                )
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(if (list == null) "Scanning… $scanned files" else "${list.size} files · ${formatBytes(total)}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = TextMuted)
                listOf("Date", "Size", "Name").forEachIndexed { i, l -> FilterChip(sortBy == i, { if (sortBy == i) newestFirst = !newestFirst else { sortBy = i; newestFirst = true } }, { Text(l + if (sortBy == i) if (newestFirst) " ↓" else " ↑" else "") }) }
            }
            if (list == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }
            else if (list.isEmpty()) Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Nothing here\n" + StorageScanner.status, color = Fg.copy(.5f)) }
            else if (gridMode) ThumbGrid(list, selected, onTap, onHold)
            else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 90.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                items(list, key = { it.path }) { f ->
                    val on = f.path in selected
                    val rowScale by animateFloatAsState(
                        targetValue = if (on) .992f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                        label = "kayx-storage-selection-scale"
                    )
                    GlassCard(Modifier.fillMaxWidth().graphicsLayer { scaleX = rowScale; scaleY = rowScale }, shape = RoundedCornerShape(18.dp), tint = if (on) Accent else Fg,
                        onClick = { if (selected.isNotEmpty()) selected = if (on) selected - f.path else selected + f.path else openScanFile(ctx, f, onOpenTool) },
                        onLongClick = { selected = if (on) selected - f.path else selected + f.path }) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (on) com.kayx.manager.ui.Icon3D(Icons.Default.CheckCircle, Accent, size = 44.dp, flip = true, contentDescription = "Selected") else com.kayx.manager.ui.FileThumb(f.path)
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(formatBytes(f.size) + "  ·  " + com.kayx.manager.ui.formatDateTime(f.modified),
                                    style = MaterialTheme.typography.labelSmall, color = Fg.copy(.53f), maxLines = 1)
                                Text(f.path.substringBeforeLast('/').removePrefix(StorageScanner.externalRoot().absolutePath), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall, color = Fg.copy(.38f))
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        val chosen = list.orEmpty().filter { it.path in selected }
        AlertDialog({ confirmDelete = false }, shape = RoundedCornerShape(26.dp), containerColor = MaterialTheme.colorScheme.surface, title = { Text("Delete ${chosen.size} file(s)?") },
            text = { Text(formatBytes(chosen.sumOf { it.size }) + if (permanent || !SettingsStore.useRecycleBin) " will be permanently deleted." else " will be moved to the recycle bin.") },
            confirmButton = { TextButton({
                confirmDelete = false
                scope.launch {
                    val n = withContext(Dispatchers.IO) {
                        if (permanent || !SettingsStore.useRecycleBin) StorageScanner.delete(ctx, chosen).first
                        else { RecycleBin.trash(chosen.map { File(it.path) }); StorageScanner.invalidate(); chosen.size }
                    }
                    selected = emptySet(); tick++
                    snack.showSnackbar("Removed $n file(s)")
                }
            }) { Text("Delete", color = DANGER) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } })
    }
    transferMove?.let { move ->
        AlertDialog(onDismissRequest = { transferMove = null }, shape = RoundedCornerShape(26.dp), containerColor = MaterialTheme.colorScheme.surface, title = { Text(if (move) "Move selected files" else "Copy selected files") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${selected.size} item(s) · destination folder")
                OutlinedTextField(value = destination, onValueChange = { destination = it }, singleLine = true, label = { Text("Folder path") }, modifier = Modifier.fillMaxWidth())
                Text("Existing names will be kept; conflicts get a numbered copy.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            } },
            confirmButton = { TextButton(onClick = {
                val sources = selected.map(::File); val target = File(destination.trim())
                transferMove = null
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching {
                        require(target.isDirectory || target.mkdirs()) { "Destination folder could not be created" }
                        FileOps.transfer(sources, target, move, Conflict.KEEP_BOTH).getOrThrow()
                    } }
                    snack.showSnackbar(result.fold({ "${if (move) "Moved" else "Copied"} $it item(s)" }, { it.message ?: "Transfer failed" }))
                    selected = emptySet(); tick++
                }
            }) { Text(if (move) "Move" else "Copy") } },
            dismissButton = { TextButton(onClick = { transferMove = null }) { Text("Cancel") } })
    }
    renameTarget?.let { target ->
        AlertDialog(onDismissRequest = { renameTarget = null }, title = { Text("Rename file") },
            text = { OutlinedTextField(renameValue, { renameValue = it }, singleLine = true, label = { Text("New name") }) },
            confirmButton = { TextButton(onClick = {
                val old = File(target.path); val newName = renameValue.trim(); renameTarget = null
                scope.launch { val result = withContext(Dispatchers.IO) { FileOps.batchRename(listOf(old), "", newName, false, 1) }; snack.showSnackbar(result.fold({ "Renamed" }, { it.message ?: "Rename failed" })); selected = emptySet(); tick++ }
            }, enabled = renameValue.isNotBlank() && !renameValue.contains('/')) { Text("Rename") } },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } })
    }
    detailsTarget?.let { target ->
        AlertDialog(onDismissRequest = { detailsTarget = null }, title = { Text(target.name) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("Path: ${target.path}", style = MaterialTheme.typography.bodySmall)
                Text("Size: ${formatBytes(target.size)}")
                Text("Modified: ${DateFormat.getDateTimeInstance().format(Date(target.modified))}")
                Text("Type: ${target.category?.label ?: "File"}")
            } },
            confirmButton = { TextButton(onClick = { detailsTarget = null }) { Text("Close") } })
    }
    if (tagDialog) AddTagDialog(selected.toList(), { tagDialog = false }) { selected = emptySet(); tagDialog = false; tick++; scope.launch { snack.showSnackbar("Tag added") } }
}

/** Pick an existing tag or type a new one and attach it to [paths]. */
@Composable
fun AddTagDialog(paths: List<String>, onDismiss: () -> Unit, onDone: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismiss, title = { Text("Add tag to ${paths.size} item(s)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Tag name") })
                TagStore.tags.keys.toList().chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { t -> AssistChip({ name = t }, { Text(t, maxLines = 1) }) }
                    }
                }
            }
        },
        confirmButton = { TextButton({ if (name.isNotBlank()) { TagStore.add(name, paths); onDone() } }) { Text("Add") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}

@Composable
fun CategoryScreen(id: String, onBack: () -> Unit, onOpenTool: (String, Tool) -> Unit) {
    when (id) {
        "LARGE" -> FileListScreen("Large files (100 MB+)", onBack, onOpenTool, permanent = true) { StorageScanner.analyze().large }
        "DUPES" -> FileListScreen("Duplicate files", onBack, onOpenTool, permanent = true) { StorageScanner.analyze().duplicates }
        "OLDVIDEOS" -> FileListScreen("Old videos", onBack, onOpenTool, permanent = true) { StorageScanner.analyze().oldVideos }
        else -> {
            val cat = runCatching { Category.valueOf(id) }.getOrNull()
            FileListScreen(cat?.label ?: id, onBack, onOpenTool, grid = cat == Category.IMAGES || cat == Category.VIDEOS) { StorageScanner.scan().filter { it.category == cat } }
        }
    }
}

@Composable
fun TagsScreen(onBack: () -> Unit, onOpenTool: (String, Tool) -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    val tag = open
    if (tag != null) {
        FileListScreen(tag, { open = null }, onOpenTool, tagContext = tag) { TagStore.files(tag) }
        return
    }
    var removeTag by remember { mutableStateOf<String?>(null) }
    ToolScaffold("Tags", onBack) { pad ->
        val tags = TagStore.tags
        if (tags.isEmpty()) Box(Modifier.fillMaxSize().padding(pad).padding(24.dp), Alignment.Center) {
            Text("No tags yet.\nSelect files in the browser, a category or a cleanup list and tap the label icon to tag them.", textAlign = TextAlign.Center, color = Fg.copy(.6f))
        } else LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tags.keys.toList(), key = { it }) { t ->
                GlassCard(Modifier.fillMaxWidth(), onClick = { open = t }, onLongClick = { removeTag = t }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.Label, null, tint = Accent)
                        Spacer(Modifier.width(12.dp))
                        Text(t, Modifier.weight(1f), fontWeight = FontWeight.Medium)
                        Text("${tags[t].orEmpty().size}", color = TextMuted)
                    }
                }
            }
        }
    }
    removeTag?.let { t ->
        AlertDialog({ removeTag = null }, title = { Text("Delete tag \"$t\"?") }, text = { Text("Your files are not deleted, only the tag.") },
            confirmButton = { TextButton({ TagStore.deleteTag(t); removeTag = null }) { Text("Delete", color = DANGER) } },
            dismissButton = { TextButton({ removeTag = null }) { Text("Cancel") } })
    }
}

// ───────────────────────── Private space ─────────────────────────

/** PIN gate for the private folder. [onUnlocked] receives the folder to open in the file browser. */
@Composable
fun PrivateSpaceScreen(onBack: () -> Unit, onUnlocked: (String) -> Unit) {
    val ctx = LocalContext.current
    val hasPin = remember { PrivateSpace.hasPin(ctx) }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    ToolScaffold("Private space", onBack) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), tint = Accent) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            com.kayx.manager.ui.Icon3D(Icons.Default.Lock, Accent, size = 66.dp, contentDescription = "Encrypted private space")
            Text(if (hasPin) "Enter your PIN" else "Create a PIN for your private space", style = MaterialTheme.typography.titleMedium)
            if (!hasPin) Text("Files are encrypted at rest with AES-256-GCM. The vault key is protected by your PIN and Android Keystore. If you forget the PIN, reset the device, or uninstall KayX, the files may be unrecoverable.",
                color = TextMuted, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(pin, { pin = it.filter(Char::isDigit).take(8); error = null }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("PIN (4–8 digits)") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            if (!hasPin) OutlinedTextField(confirm, { confirm = it.filter(Char::isDigit).take(8); error = null }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Confirm PIN") },
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            error?.let { Text(it, color = DANGER) }
            Button({
                when {
                    pin.length < 4 -> error = "Use at least 4 digits"
                    !hasPin && pin != confirm -> error = "PINs do not match"
                    else -> scope.launch {
                        busy = true
                        val accepted = withContext(Dispatchers.IO) {
                            runInterruptible {
                                if (hasPin) PrivateSpace.verify(ctx, pin)
                                else PrivateSpace.setPin(ctx, pin).isSuccess
                            }
                        }
                        busy = false
                        if (accepted) onUnlocked(PrivateSpace.dir(ctx).absolutePath) else error = if (hasPin) "Wrong PIN or encrypted vault could not be opened" else "Could not create encrypted private vault"
                    }
                }
            }, enabled = !busy && pin.length >= 4 && (hasPin || confirm.length >= 4), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(if (hasPin) "Unlock private space" else "Create private space")
            }
                }
            }
        }
    }
}

// ───────────────────────── Space cleanup ─────────────────────────

private data class UnusedApp(val label: String, val pkg: String, val size: Long)

private fun hasUsageAccess(ctx: Context): Boolean = runCatching {
    val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    mode == AppOpsManager.MODE_ALLOWED
}.getOrDefault(false)

/** User apps that were not opened in the last 30 days (needs Usage access). */
private fun unusedApps(ctx: Context): List<UnusedApp> = runCatching {
    val pm = ctx.packageManager
    val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val now = System.currentTimeMillis(); val cutoff = now - 30L * 24 * 3600 * 1000
    val last = HashMap<String, Long>()
    usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, cutoff, now).orEmpty().forEach { last[it.packageName] = maxOf(last[it.packageName] ?: 0L, it.lastTimeUsed) }
    pm.getInstalledApplications(0).filter { ai ->
        (ai.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && ai.packageName != ctx.packageName &&
            pm.getLaunchIntentForPackage(ai.packageName) != null && (last[ai.packageName] ?: 0L) < cutoff &&
            (runCatching { pm.getPackageInfo(ai.packageName, 0).firstInstallTime }.getOrDefault(0L)) < cutoff
    }.map { UnusedApp(pm.getApplicationLabel(it).toString(), it.packageName, File(it.sourceDir).length()) }.sortedByDescending { it.size }
}.getOrDefault(emptyList())

@Composable
fun CleanupScreen(onBack: () -> Unit, onOpenTool: (String, Tool) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var refresh by remember { mutableStateOf(0) }
    var freed by remember { mutableStateOf<Long?>(null) }
    var confirm by remember { mutableStateOf<Pair<String, List<ScanFile>>?>(null) }
    var showUnused by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var usageOk by remember { mutableStateOf(hasUsageAccess(ctx)) }
    var showTutorial by remember { mutableStateOf(!SettingsStore.cleanupTutorialSeen) }

    val analysis by produceState<CleanupAnalysis?>(StorageScanner.cachedAnalysis(), refresh) {
        value = withContext(Dispatchers.IO) { StorageScanner.analyze() }
    }
    val unused by produceState(emptyList<UnusedApp>(), usageOk, refresh) {
        value = if (usageOk) withContext(Dispatchers.IO) { unusedApps(ctx) } else emptyList()
    }
    val device by produceState<Pair<Long, Long>?>(null, refresh) {
        value = withContext(Dispatchers.IO) { StorageScanner.deviceStorage() }
    }
    val a = analysis
    // App APK size is not a reliable estimate of space reclaimed by uninstalling an app,
    // so it is intentionally excluded from this file-cleanup estimate.
    val reclaim = remember(a) {
        a?.let { (it.duplicates + it.oldVideos + it.whatsappJunk + it.temporaryFiles).distinctBy { f -> f.path } }.orEmpty()
    }
    val reclaimBytes = reclaim.sumOf { it.size }

    fun ask(title: String, files: List<ScanFile>) {
        if (deleting) return
        val unique = files.distinctBy { it.path }
        if (unique.isEmpty()) scope.launch { snack.showSnackbar("Nothing to clean up") }
        else confirm = title to unique
    }

    ToolScaffold("Space cleanup", onBack, snack, actions = {
        IconButton(onClick = { showTutorial = true }) {
            Icon(Icons.Default.HelpOutline, contentDescription = "Space cleanup tutorial")
        }
        IconButton(onClick = { if (!deleting) { refresh++; freed = null } }, enabled = !deleting) {
            Icon(Icons.Default.Refresh, contentDescription = "Refresh cleanup scan")
        }
    }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Premium recovery summary with restrained depth and a lightweight spring response.
            GlassCard(
                Modifier.fillMaxWidth().pointerInput(deleting) {
                    var horizontalDrag = 0f
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, amount -> horizontalDrag += amount; change.consume() },
                        onDragEnd = {
                            when {
                                horizontalDrag > 80f && !deleting -> { refresh++; freed = null }
                                horizontalDrag < -80f -> showTutorial = true
                            }
                            horizontalDrag = 0f
                        },
                        onDragCancel = { horizontalDrag = 0f }
                    )
                },
                shape = RoundedCornerShape(28.dp), tint = Accent
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("SPACE RECOVERY", style = MaterialTheme.typography.labelSmall,
                                color = TextMuted, fontWeight = FontWeight.Bold)
                            Text("Find room to breathe", style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold)
                        }
                        com.kayx.manager.ui.Icon3D(Icons.Default.AutoAwesome, Accent, size = 48.dp,
                            contentDescription = "Space recovery")
                    }
                    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        if (a == null) {
                            CircularProgressIndicator(Modifier.size(28.dp), color = Accent, strokeWidth = 2.dp)
                            Text("Analyzing storage…", color = TextMuted)
                        } else {
                            Text(formatBytes(reclaimBytes), fontSize = 34.sp, lineHeight = 38.sp,
                                fontWeight = FontWeight.Bold, color = Fg)
                            Text("potentially recoverable", style = MaterialTheme.typography.labelMedium,
                                color = TextMuted, modifier = Modifier.padding(bottom = 5.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (a == null) "Scanning files safely" else "${reclaim.size} reviewed file candidates",
                            Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        if (a != null) Text(StorageScanner.status, style = MaterialTheme.typography.labelSmall,
                            color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KayXMetricTile(
                            label = "Duplicates",
                            value = a?.duplicates?.size?.toString() ?: "—",
                            icon = Icons.Default.ContentCopy,
                            tint = Color(0xFF7D8DF5),
                            modifier = Modifier.weight(1f),
                            detail = a?.let { formatBytes(it.duplicateBytes) }
                        )
                        KayXMetricTile(
                            label = "Old videos",
                            value = a?.oldVideos?.size?.toString() ?: "—",
                            icon = Icons.Default.Movie,
                            tint = Color(0xFFE27C69),
                            modifier = Modifier.weight(1f),
                            detail = a?.let { formatBytes(it.oldVideoBytes) }
                        )
                        KayXMetricTile(
                            label = "Temporary",
                            value = a?.temporaryFiles?.size?.toString() ?: "—",
                            icon = Icons.Default.DeleteSweep,
                            tint = Color(0xFF35B69B),
                            modifier = Modifier.weight(1f),
                            detail = a?.let { formatBytes(it.temporaryBytes) }
                        )
                    }
                    if (a == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
                    Button(
                        onClick = { ask("Clean up all", reclaim) },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = a != null && reclaim.isNotEmpty() && !deleting
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Review all cleanup")
                    }
                    if (deleting) {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
                        Text("Deleting selected files…", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            }

            // Device usage is loaded on IO and kept separate from the estimated reclaimable amount.
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        com.kayx.manager.ui.Icon3D(Icons.Default.Storage, Accent, size = 38.dp,
                            contentDescription = "Device storage")
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Device storage", fontWeight = FontWeight.SemiBold)
                            Text("Internal shared storage", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        if (device != null) Text("${((device!!.first - device!!.second).toDouble() / device!!.first.coerceAtLeast(1L) * 100).toInt()}% used",
                            style = MaterialTheme.typography.labelMedium, color = Accent)
                    }
                    if (device != null) {
                        val used = (device!!.first - device!!.second).coerceAtLeast(0L)
                        LinearProgressIndicator(
                            progress = { (used.toDouble() / device!!.first.coerceAtLeast(1L)).toFloat().coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = Accent, trackColor = Fg.copy(.10f)
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${formatBytes(used)} used", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("${formatBytes(device!!.second)} free", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    } else {
                        Text("Storage information unavailable", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                    }
                }
            }

            freed?.let {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), tint = Accent) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Accent)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Cleanup completed", fontWeight = FontWeight.SemiBold)
                            Text("${formatBytes(it)} actually freed", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                    }
                }
            }

            Section("Recommended cleanup") {
                CleanRow(Icons.Default.FileCopy, "Duplicate files", a?.duplicateBytes,
                    buttonText = "Review", onClean = { onOpenTool("DUPES", Tool.CATEGORY) })
                CleanRow(Icons.Default.Movie, "Old videos · 6+ months", a?.oldVideoBytes,
                    onClean = { ask("Old videos (6+ months)", a?.oldVideos.orEmpty()) })
                CleanRow(Icons.Default.DeleteSweep, "Temporary files · 30+ days", a?.temporaryBytes,
                    onClean = { ask("Old temporary files", a?.temporaryFiles.orEmpty()) })
            }

            Section("Apps & messaging") {
                CleanRow(Icons.AutoMirrored.Filled.Chat, "WhatsApp media & status", a?.whatsappBytes,
                    onClean = { ask("WhatsApp cache & status files", a?.whatsappJunk.orEmpty()) })
                CleanRow(Icons.Default.Apps, "Unused apps · 30+ days", null,
                    if (usageOk) "Review" else "Allow access",
                    detail = if (usageOk) "${unused.size} apps found · APK size only" else "Usage access required",
                    onClean = {
                        if (usageOk) {
                            if (unused.isEmpty()) scope.launch { snack.showSnackbar("No unused apps found") }
                            else showUnused = true
                        } else {
                            runCatching {
                                ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS,
                                    Uri.parse("package:${ctx.packageName}")))
                            }.onFailure { runCatching { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }
                        }
                    })
                CleanRow(Icons.Default.Layers, "Manage installed apps", null, "Open",
                    detail = "Installed apps and app details",
                    onClean = { onOpenTool("", Tool.APPS) })
            }

            Section("Browse by category") {
                val tiles = listOf(
                    Triple("Images", Icons.Default.Image, Category.IMAGES),
                    Triple("Videos", Icons.Default.Movie, Category.VIDEOS),
                    Triple("Audio", Icons.Default.MusicNote, Category.AUDIO),
                    Triple("Documents", Icons.Default.Description, Category.DOCUMENTS),
                    Triple("APK files", Icons.Default.Android, Category.APKS),
                    Triple("Archives", Icons.Default.Archive, Category.ARCHIVES)
                )
                tiles.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { (name, icon, category) ->
                            val files = a?.of(category).orEmpty()
                            CleanupTile(
                                modifier = Modifier.weight(1f).padding(2.dp),
                                icon = icon,
                                title = name,
                                subtitle = "${files.size} files",
                                amount = if (a == null) "Scanning…" else formatBytes(files.sumOf { it.size }),
                                onClick = { onOpenTool(category.name, Tool.CATEGORY) }
                            )
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                val large = a?.large.orEmpty()
                CleanupTile(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 4.dp),
                    icon = Icons.Default.Folder,
                    title = "Large files · 100 MB+",
                    subtitle = "${large.size} files",
                    amount = if (a == null) "Scanning…" else formatBytes(large.sumOf { it.size }),
                    onClick = { onOpenTool("LARGE", Tool.CATEGORY) }
                )
            }

            if (deleting) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                    Spacer(Modifier.width(8.dp))
                    Text("Please keep KayX open until cleanup finishes.", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }
    }


    if (showTutorial) {
        AlertDialog(
            onDismissRequest = {
                showTutorial = false
                SettingsStore.markCleanupTutorialSeen()
            },
            shape = RoundedCornerShape(26.dp),
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Explore, Accent, size = 38.dp,
                        contentDescription = "Cleanup guide")
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Space cleanup guide")
                        Text("A faster, safer way to reclaim storage",
                            style = MaterialTheme.typography.labelSmall, color = TextMuted)
                    }
                }
            },
            text = {
                Column(
                    Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(13.dp)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.SwipeRight, contentDescription = null, tint = Accent)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Swipe right on the recovery card", fontWeight = FontWeight.SemiBold)
                            Text("Run a fresh storage analysis. Swipe left to reopen this guide.",
                                style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.TouchApp, contentDescription = null, tint = Accent)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Tap a category", fontWeight = FontWeight.SemiBold)
                            Text("Open Images, Videos, Audio, Documents, APKs, Archives or Large files.",
                                style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.FactCheck, contentDescription = null, tint = Accent)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Review before deleting", fontWeight = FontWeight.SemiBold)
                            Text("Check the candidate list and confirm permanent deletion. Duplicate review keeps one original copy.",
                                style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = Accent)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Your files stay in control", fontWeight = FontWeight.SemiBold)
                            Text("Unused-app suggestions never uninstall silently. Android always asks for confirmation.",
                                style = MaterialTheme.typography.bodySmall, color = TextMuted)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showTutorial = false
                    SettingsStore.markCleanupTutorialSeen()
                }) { Text("Got it") }
            }
        )
    }

    confirm?.let { (title, files) ->
        AlertDialog(
            onDismissRequest = { if (!deleting) confirm = null },
            shape = RoundedCornerShape(26.dp),
            title = { Text(title) },
            text = {
                Text("Permanently delete ${files.size} file(s) (${formatBytes(files.sumOf { it.size })})? This cannot be undone." +
                    if (title.startsWith("Duplicate") || title == "Clean up all")
                        "\\nOne original copy of each duplicate is kept."
                    else if (title == "Old temporary files")
                        "\\nOnly temporary/partial files older than 30 days and larger than 1 MB are included."
                    else "")
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!deleting) {
                        deleting = true
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) { StorageScanner.delete(ctx, files) }
                                freed = result.second
                                confirm = null
                                refresh++
                                snack.showSnackbar("Deleted ${result.first} file(s) · ${formatBytes(result.second)} freed")
                            } catch (error: Exception) {
                                snack.showSnackbar("Cleanup failed: ${error.message ?: "Unknown error"}")
                            } finally {
                                deleting = false
                            }
                        }
                    }
                }, enabled = !deleting) {
                    if (deleting) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    else Text("Delete permanently", color = DANGER)
                }
            },
            dismissButton = {
                TextButton(onClick = { if (!deleting) confirm = null }, enabled = !deleting) { Text("Cancel") }
            }
        )
    }

    if (showUnused) AlertDialog(
        onDismissRequest = { showUnused = false },
        shape = RoundedCornerShape(26.dp),
        title = { Text("Unused apps · 30+ days") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text("These apps have not been used recently. Android will handle the uninstall confirmation; app data and final reclaimed space depend on the app and system.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
                Spacer(Modifier.height(8.dp))
                unused.forEach { app ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("Installed package · ${formatBytes(app.size)} APK", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        }
                        TextButton(onClick = {
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}"))) }
                                .onFailure { scope.launch { snack.showSnackbar("Could not open Android uninstall screen") } }
                        }) { Text("Uninstall", color = DANGER) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { showUnused = false; usageOk = hasUsageAccess(ctx); refresh++ }) { Text("Close") }
        }
    )
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Fg)
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(vertical = 5.dp), content = content)
        }
    }
}

@Composable
private fun CleanRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    name: String,
    bytes: Long?,
    buttonText: String = "Clean up",
    detail: String? = null,
    onClean: () -> Unit
 ) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) .985f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "kayx-cleanup-row-press"
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                rotationX = if (pressed) 1f else 0f
                cameraDistance = 20f * density
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClean),
        verticalAlignment = Alignment.CenterVertically
    ) {
        com.kayx.manager.ui.Icon3D(icon, Accent, size = 42.dp, contentDescription = name, pressed = pressed)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(bytes?.let(::formatBytes) ?: detail ?: "Review system access",
                style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
        FilledTonalButton(onClick = onClean, contentPadding = PaddingValues(horizontal = 13.dp, vertical = 5.dp)) {
            Text(buttonText)
        }
    }
}

@Composable
private fun CleanupTile(
    modifier: Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    amount: String,
    onClick: () -> Unit
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) .965f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "kayx-cleanup-tile-press"
    )
    GlassCard(
        modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            rotationX = if (pressed) 2f else 0f
            cameraDistance = 18f * density
        },
        shape = RoundedCornerShape(21.dp),
        onClick = onClick
    ) {
        Column(
            Modifier.fillMaxWidth().height(136.dp).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            com.kayx.manager.ui.Icon3D(icon, Accent, size = 34.dp, contentDescription = title)
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextMuted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(amount, style = MaterialTheme.typography.labelMedium, color = Accent,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Default.ArrowForward, contentDescription = "Open $title",
                    tint = TextMuted, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** Gallery-style grid grouped by day, like the system file manager's Images and Videos tabs. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ThumbGrid(list: List<ScanFile>, selected: Set<String>, onTap: (ScanFile) -> Unit, onHold: (ScanFile) -> Unit) {
    val groups = remember(list) {
        val dayMs = 24L * 3600 * 1000
        val now = System.currentTimeMillis()
        val tz = java.util.TimeZone.getDefault()
        fun day(t: Long) = (t + tz.getOffset(t)) / dayMs
        val today = day(now)
        val fmt = DateFormat.getDateInstance(DateFormat.LONG)
        list.groupBy { day(it.modified) }.map { (d, files) ->
            (when (d) { today -> "Today"; today - 1 -> "Yesterday"; else -> fmt.format(Date(files.first().modified)) }) to files        }
    }
    androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
        androidx.compose.foundation.lazy.grid.GridCells.Fixed(4), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(4.dp, 0.dp, 4.dp, 90.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        groups.forEach { (title, files) ->
            item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }, key = "h$title") {
                Text(title, Modifier.padding(8.dp, 10.dp, 8.dp, 4.dp), style = MaterialTheme.typography.labelLarge, color = Fg.copy(.7f))
            }
            gridItems(files, key = { it.path }) { f ->
                val on = f.path in selected
                Box(Modifier.aspectRatio(1f).combinedClickable(onClick = { onTap(f) }, onLongClick = { onHold(f) })) {
                    com.kayx.manager.ui.FileThumb(f.path, Dp.Unspecified, Modifier.fillMaxSize(), square = true)
                    if (f.category == Category.VIDEOS) Icon(Icons.Default.PlayCircle, null, tint = Color.White.copy(.9f), modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).size(20.dp))
                    if (on) Box(Modifier.fillMaxSize().background(Accent.copy(.35f))) { Icon(Icons.Default.CheckCircle, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(22.dp)) }
                }
            }
        }
    }
}