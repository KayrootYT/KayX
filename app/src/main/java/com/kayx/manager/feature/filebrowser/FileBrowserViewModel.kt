package com.kayx.manager.feature.filebrowser

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kayx.manager.data.archive.ArchiveRepository
import android.content.Context
import android.net.Uri
import com.kayx.manager.data.apk.ApkSignRepo
import com.kayx.manager.data.archive.ArchiveEdit
import com.kayx.manager.data.archive.MultiExtract
import com.kayx.manager.data.filesystem.Conflict
import com.kayx.manager.data.filesystem.ExternalOps
import com.kayx.manager.data.filesystem.RecycleBin
import com.kayx.manager.data.filesystem.FileOps
import com.kayx.manager.data.filesystem.FileOperationJournal
import com.kayx.manager.data.filesystem.OfflineTransferRecoveryStore
import com.kayx.manager.data.filesystem.TransferOperationStore
import com.kayx.manager.data.filesystem.TransferCommandStore
import com.kayx.manager.data.filesystem.FileOperationSounds
import com.kayx.manager.data.filesystem.FileActionSound
import com.kayx.manager.data.filesystem.FileRepository
import com.kayx.manager.data.filesystem.StorageLocation
import com.kayx.manager.data.filesystem.StorageLocationRepository
import com.kayx.manager.data.filesystem.SafRepository
import com.kayx.manager.data.filesystem.FileSearchCategory
import com.kayx.manager.data.storage.OfflineStorageInventory
import com.kayx.manager.data.storage.OfflineStorageInventorySnapshotStore
import com.kayx.manager.data.storage.StorageScanner
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.domain.model.FileItem
import com.kayx.manager.domain.model.SortBy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runInterruptible
import java.io.File
import java.security.MessageDigest

data class BrowserState(
    val root: String = "",
    val dir: String = "",
    val items: List<FileItem> = emptyList(),
    val primarySelected: Set<String> = emptySet(),
    val secondarySelected: Set<String> = emptySet(),
    val clipboard: List<String> = emptyList(),
    val cut: Boolean = false,
    val query: String = "",
    val searching: Boolean = false,
    val showHidden: Boolean = false,
    val sort: SortBy = SortBy.NAME,
    val loading: Boolean = false,
    val message: String? = null,
    val secondaryDir: String = "",
    val secondaryItems: List<FileItem> = emptyList(),
    val dualPane: Boolean = false,
    val activePane: Int = 0,
    val grep: Boolean = false,
    val searchCategory: FileSearchCategory = FileSearchCategory.ALL,
    val conflicts: List<String> = emptyList(),
    val transferProgress: TransferProgress? = null,
    val transferControl: FileOps.TransferControl? = null,
    /** false = both panes side by side (MT-style split); true = full-screen panes you swipe between. */
    val tabMode: Boolean = false,
    /** Per-pane folder history (index 0 = left/first tab, 1 = right/second tab). */
    val backStacks: List<List<String>> = listOf(emptyList(), emptyList()),
    val fwdStacks: List<List<String>> = listOf(emptyList(), emptyList()),
    /** Paths that were just copied/moved; shown highlighted (green) until the next navigation. */
    val recent: Set<String> = emptySet(),
    /** A transfer waiting for the user to resolve name conflicts. */
    val pending: PendingTransfer? = null,
    /** A failed transfer can be retried from its original source/destination plan. */
    val retryTransfer: RetryTransfer? = null,
    /** Independent browser tabs; panes are two presentation windows over these tab records. */
    val tabs: List<BrowserTab> = listOf(BrowserTab(), BrowserTab()),
    val activeTab: Int = 0,
    val undoAvailable: Boolean = false,
    val transferOperationId: String? = null,
    val fileAction: FileActionVisualState? = null
) {
    /** Selection belongs to the active pane; the two panes never share selection state. */
    val selected: Set<String> get() = if (dualPane && activePane == 1) secondarySelected else primarySelected
    /** Index of the pane that currently receives actions (always 0 in single-pane mode). */
    val activeIdx: Int get() = if (dualPane && activePane == 1) 1 else 0
    /** Folder of the pane that is NOT active: the target of "Copy ->" / "Move ->". */
    val otherDir: String get() = if (activePane == 1) dir else secondaryDir
    val canBack: Boolean get() = backStacks[activeIdx].isNotEmpty()
    val canForward: Boolean get() = fwdStacks[activeIdx].isNotEmpty()
}

data class TransferProgress(
    val completed: Int,
    val total: Int,
    val currentName: String,
    val moving: Boolean = false,
    val completedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val bytesPerSecond: Long = 0L,
    val etaSeconds: Long? = null
) {
    val fraction: Float get() = if (totalBytes > 0L) (completedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
        else if (total <= 0) 0f else completed.toFloat() / total
}

data class BrowserTab(
    val path: String = "",
    val selected: Set<String> = emptySet()
)

/** Files + destination remembered while the conflict dialog is open. [sourcePane] is null for clipboard pastes. */
data class PendingTransfer(val files: List<String>, val dst: String, val cut: Boolean, val sourcePane: Int?, val fromClipboard: Boolean)

data class RetryTransfer(
    val files: List<String>,
    val dst: String,
    val cut: Boolean,
    val sourcePane: Int?,
    val fromClipboard: Boolean,
    val policy: Conflict
)

internal enum class NavMove { PUSH, BACK, FORWARD }

internal fun isBrowserReloadSnapshotCurrent(current: BrowserState, snapshot: BrowserState): Boolean =
    current.dir == snapshot.dir &&
        current.secondaryDir == snapshot.secondaryDir &&
        current.query == snapshot.query &&
        current.searching == snapshot.searching &&
        current.showHidden == snapshot.showHidden &&
        current.grep == snapshot.grep &&
        current.searchCategory == snapshot.searchCategory &&
        current.sort == snapshot.sort &&
        current.dualPane == snapshot.dualPane &&
        current.activePane == snapshot.activePane &&
        current.activeTab == snapshot.activeTab

internal fun updateBrowserTabPath(tabs: List<BrowserTab>, index: Int, path: String): List<BrowserTab> {
    if (tabs.isEmpty()) return listOf(BrowserTab(path))
    val safeIndex = index.coerceIn(0, tabs.lastIndex)
    return tabs.toMutableList().also { current ->
        current[safeIndex] = current[safeIndex].copy(path = path, selected = emptySet())
    }
}

internal fun updateBrowserTabSelection(tabs: List<BrowserTab>, index: Int, selected: Set<String>): List<BrowserTab> {
    if (tabs.isEmpty()) return tabs
    val safeIndex = index.coerceIn(0, tabs.lastIndex)
    return tabs.toMutableList().also { current ->
        current[safeIndex] = current[safeIndex].copy(selected = selected)
    }
}

internal fun encodeBrowserPaths(paths: List<String>): String = paths.joinToString("\n") { path ->
    java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(path.toByteArray(Charsets.UTF_8))
}

internal fun decodeBrowserPaths(encoded: String?): List<String> = encoded.orEmpty()
    .lineSequence()
    .filter { it.isNotBlank() }
    .mapNotNull { value ->
        runCatching { String(java.util.Base64.getUrlDecoder().decode(value), Charsets.UTF_8) }.getOrNull()
    }
    .toList()

class FileBrowserViewModel(private val repo: FileRepository = FileRepository(), private val archive: ArchiveRepository = ArchiveRepository()) : ViewModel() {
    private val storageLocations = StorageLocationRepository()
    private val storageTransfers = com.kayx.manager.data.filesystem.StorageTransferRepository()
    private val _s = MutableStateFlow(BrowserState(showHidden = SettingsStore.showHidden, sort = SettingsStore.defaultSort, dualPane = SettingsStore.dualPane, tabMode = SettingsStore.dualTabs))
    private var applied = Triple(SettingsStore.showHidden, SettingsStore.defaultSort, SettingsStore.dualPane)
    private var appContext: Context? = null
    private var operationJournal: FileOperationJournal? = null
    private var transferRecoveryStore: OfflineTransferRecoveryStore? = null
    private var transferOperationStore: TransferOperationStore? = null
    private var transferCommandStore: TransferCommandStore? = null

    private fun beginFileAction(kind: FileActionKind, title: String, fileName: String): String {
        val id = java.util.UUID.randomUUID().toString()
        _s.update { it.copy(fileAction = FileActionVisualState(id, kind, title, fileName)) }
        return id
    }

    private fun updateFileAction(id: String, progress: Float? = null, detail: String? = null) {
        _s.update { current ->
            val active = current.fileAction
            if (active?.id != id) current else current.copy(fileAction = active.copy(progress = progress, detail = detail))
        }
    }

    private fun finishFileAction(id: String, success: Boolean, detail: String? = null) {
        val current = _s.value.fileAction
        if (current?.id != id) return
        val finalTitle = if (success) current.title else "${current.title} failed"
        _s.update { state ->
            val active = state.fileAction
            if (active?.id != id) state else state.copy(
                fileAction = active.copy(
                    title = finalTitle,
                    progress = if (success) 1f else active.progress,
                    detail = detail ?: if (success) "Completed" else "Failed",
                    complete = true
                )
            )
        }
        // Keep the final result (and any Retry affordance) visible for five seconds.
        // Operation-id guard prevents this timer from clearing a newer action.
        viewModelScope.launch {
            delay(5_000)
            _s.update { state ->
                if (state.fileAction?.id == id) state.copy(fileAction = null, retryTransfer = null)
                else state
            }
        }
    }
    val state: StateFlow<BrowserState> = _s

    fun attachSearchContext(context: Context) {
        val app = context.applicationContext
        appContext = app
        operationJournal = FileOperationJournal(app.filesDir)
        transferRecoveryStore = OfflineTransferRecoveryStore(app.filesDir)
        transferOperationStore = TransferOperationStore(app.filesDir)
        transferCommandStore = TransferCommandStore(app.filesDir)
        _s.update { it.copy(undoAvailable = operationJournal?.entries()?.isNotEmpty() == true) }
        repo.attachSearchContext(app)

        // Never mark a live WorkManager transfer interrupted during Activity/ViewModel recreation.
        viewModelScope.launch(Dispatchers.IO) {
            val store = transferOperationStore ?: return@launch
            val manager = androidx.work.WorkManager.getInstance(app)
            val commands = transferCommandStore ?: return@launch
            val operations = store.list()
            val activeWork = operations.associate { operation ->
                val infos = runCatching {
                    manager.getWorkInfosForUniqueWork(
                        com.kayx.manager.data.filesystem.StorageTransferWorker.UNIQUE_PREFIX + operation.id
                    ).get()
                }.getOrDefault(emptyList())
                operation.id to infos.any { !it.state.isFinished }
            }

            // If the app restarted after the user cancelled a queued transfer but before
            // WorkManager ever started it, settle that explicit intent here. Do not enqueue
            // it again and do not let the generic recovery marker produce a false warning.
            val reconciled = operations.map { operation ->
                val cancelBeforeStart = activeWork[operation.id] != true &&
                    com.kayx.manager.data.filesystem.StorageTransferWorker.shouldFinalizeCancelBeforeStart(
                        operation.state, commands.command(operation.id)
                    )
                if (!cancelBeforeStart) operation else {
                    val cancelled = operation.copy(state = TransferOperationStore.OperationState.CANCELLED)
                    if (store.update(cancelled)) {
                        commands.clear(operation.id)
                        cancelled
                    } else operation
                }
            }
            reconciled.filter { it.state == TransferOperationStore.OperationState.QUEUED &&
                activeWork[it.id] != true && commands.command(it.id) != TransferCommandStore.Command.CANCEL
            }.forEach {
                com.kayx.manager.data.filesystem.StorageTransferWorker.enqueue(app, it.id)
            }
            if (activeWork.values.none { it }) {
                val recovered = runCatching { store.recoverInterrupted() }.getOrDefault(emptyList())
                recovered.filter { it.state == TransferOperationStore.OperationState.NEEDS_REVIEW ||
                    it.state in setOf(TransferOperationStore.OperationState.COMPLETED,
                        TransferOperationStore.OperationState.FAILED, TransferOperationStore.OperationState.CANCELLED)
                }.forEach { transferCommandStore?.clear(it.id) }
                val recoveryRecord = transferRecoveryStore?.load()
                // Older builds incorrectly left a NEEDS_REVIEW recovery marker after an
                // explicit user cancellation. Reconcile only an exact matching CANCELLED
                // operation; never clear an unrelated or genuinely interrupted transfer.
                val cancelledRecordMatches = recoveryRecord != null && recovered.any { operation ->
                    operation.state == TransferOperationStore.OperationState.CANCELLED &&
                        operation.destinationKey == recoveryRecord.destination &&
                        operation.moving == recoveryRecord.moving &&
                        operation.items.map { it.sourceKey } == recoveryRecord.sources
                }
                if (cancelledRecordMatches) transferRecoveryStore?.clear()
                val interrupted = if (cancelledRecordMatches) null else transferRecoveryStore?.markInterrupted()
                if (recovered.any { it.state == TransferOperationStore.OperationState.NEEDS_REVIEW } || interrupted != null) {
                    withContext(Dispatchers.Main) {
                        _s.update { state -> state.copy(message =
                            "A previous transfer was interrupted and needs review. Inspect source and destination; no uncertain transfer was replayed."
                        ) }
                    }
                }
            }
        }
    }

    /** Start a browsing session at [path] (this becomes the root). */
    fun start(path: String) {
        val context = appContext
        val saved = context?.getSharedPreferences("kayx_browser_storage", Context.MODE_PRIVATE)
        val grantedTrees = context?.let { SafRepository.persistedTrees(it).map(Uri::toString).toSet() }.orEmpty()
        // Restore SAF only when reopening the normal browser entry point. Never override an
        // explicit path such as a Private Space session supplied by MainActivity.
        val mayRestoreSaf = path == SettingsStore.browserPath || path == "/sdcard" || path == "/storage/emulated/0"
        val restoredPrimarySaf = if (mayRestoreSaf) saved?.getString("primary_saf", null)?.let { key ->
            val location = StorageLocation.fromStableKey(key) as? StorageLocation.Saf
            location?.takeIf {
                context != null && it.treeUri in grantedTrees &&
                    runCatching { SafRepository.findByRelativePath(context, Uri.parse(it.treeUri), it.relativePath)?.isDirectory == true }.getOrDefault(false)
            }?.stableKey()
        } else null
        val restoredSecondarySaf = if (mayRestoreSaf) saved?.getString("secondary_saf", null)?.let { key ->
            val location = StorageLocation.fromStableKey(key) as? StorageLocation.Saf
            location?.takeIf {
                context != null && it.treeUri in grantedTrees &&
                    runCatching { SafRepository.findByRelativePath(context, Uri.parse(it.treeUri), it.relativePath)?.isDirectory == true }.getOrDefault(false)
            }?.stableKey()
        } else null
        val primary = restoredPrimarySaf ?: path
        if (_s.value.root == primary) { reload(); return }
        val storedSecondary = SettingsStore.browserSecondaryPath
        val restoredSecondary = restoredSecondarySaf ?: when (val storedLocation = StorageLocation.fromStableKey(storedSecondary)) {
            is StorageLocation.Saf -> storedLocation.takeIf { it.treeUri in grantedTrees }?.stableKey()
            is StorageLocation.Local -> storedLocation.directory.takeIf { it.isDirectory }?.absolutePath
            null -> storedSecondary.takeIf { it.isNotBlank() && File(it).isDirectory }
        }
            ?: primary
        fun restorable(key: String): Boolean = when (val location = StorageLocation.fromStableKey(key)
            ?: File(key).takeIf { it.isAbsolute }?.let { StorageLocation.Local(it) }) {
            is StorageLocation.Saf -> context != null && location.treeUri in grantedTrees &&
                runCatching { SafRepository.findByRelativePath(context, Uri.parse(location.treeUri), location.relativePath)?.isDirectory == true }.getOrDefault(false)
            is StorageLocation.Local -> location.directory.isDirectory && location.directory.canRead()
            null -> false
        }
        val restoredTabs = if (mayRestoreSaf) decodeBrowserPaths(saved?.getString("tabs", null))
            .filter(::restorable).map(::BrowserTab)
            .distinctBy { it.path.trimEnd('/').ifEmpty { "/" } }.take(32) else emptyList()
        // A fresh single-pane session starts with one tab. Extra tabs exist only after an explicit + tap.
        val tabs = restoredTabs.ifEmpty {
            if (SettingsStore.dualPane) listOf(BrowserTab(primary), BrowserTab(restoredSecondary))
            else listOf(BrowserTab(primary))
        }
        val activeTab = (saved?.getInt("active_tab", 0) ?: 0).coerceIn(0, tabs.lastIndex)
        val restoredDir = if (!SettingsStore.dualPane) tabs[activeTab].path else primary
        val restoredActive = (saved?.getInt("active_pane", SettingsStore.browserActivePane) ?: SettingsStore.browserActivePane).coerceIn(0, 1)
        val back = if (mayRestoreSaf) decodeBrowserPaths(saved?.getString("back_primary", null)).filter(::restorable).takeLast(50) else emptyList()
        val forward = if (mayRestoreSaf) decodeBrowserPaths(saved?.getString("forward_primary", null)).filter(::restorable).takeLast(50) else emptyList()
        val secondaryBack = if (mayRestoreSaf) decodeBrowserPaths(saved?.getString("back_secondary", null)).filter(::restorable).takeLast(50) else emptyList()
        val secondaryForward = if (mayRestoreSaf) decodeBrowserPaths(saved?.getString("forward_secondary", null)).filter(::restorable).takeLast(50) else emptyList()
        _s.update { it.copy(root = primary, dir = restoredDir, secondaryDir = restoredSecondary, secondaryItems = emptyList(),
            activePane = if (SettingsStore.dualPane) restoredActive else 0, dualPane = SettingsStore.dualPane,
            backStacks = listOf(back, secondaryBack), fwdStacks = listOf(forward, secondaryForward), recent = emptySet(),
            tabs = tabs, activeTab = if (SettingsStore.dualPane) 0 else activeTab) }
        SettingsStore.updateBrowserSession(primary, restoredSecondary, restoredActive)
        persistSafBrowserSession(_s.value)
        reload()
    }

    private fun persistSafBrowserSession(state: BrowserState) {
        val context = appContext ?: return
        fun isPublicPath(key: String): Boolean = when (val location = StorageLocation.fromStableKey(key)
            ?: File(key).takeIf { it.isAbsolute }?.let { StorageLocation.Local(it) }) {
            is StorageLocation.Saf -> true
            is StorageLocation.Local -> {
                val path = runCatching { location.directory.canonicalPath }.getOrNull()
                if (path == null) false else {
                    val privateRoots = listOf(context.filesDir, context.cacheDir, context.noBackupFilesDir)
                        .mapNotNull { runCatching { it.canonicalPath.trimEnd(File.separatorChar) + File.separator }.getOrNull() }
                    privateRoots.none { path == it.removeSuffix(File.separator) || path.startsWith(it) }
                }
            }
            null -> false
        }
        val prefs = context.getSharedPreferences("kayx_browser_storage", Context.MODE_PRIVATE)
        val editor = prefs.edit()
            .putString("primary_saf", state.dir.takeIf { StorageLocation.fromStableKey(it) is StorageLocation.Saf })
            .putString("secondary_saf", state.secondaryDir.takeIf { StorageLocation.fromStableKey(it) is StorageLocation.Saf })
            .putInt("active_pane", state.activePane.coerceIn(0, 1))
        if (isPublicPath(state.dir) && state.tabs.all { isPublicPath(it.path) }) {
            editor.putString("tabs", encodeBrowserPaths(state.tabs.map { it.path }))
                .putInt("active_tab", state.activeTab.coerceIn(0, state.tabs.lastIndex))
                .putString("back_primary", encodeBrowserPaths(state.backStacks[0].filter(::isPublicPath)))
                .putString("forward_primary", encodeBrowserPaths(state.fwdStacks[0].filter(::isPublicPath)))
                .putString("back_secondary", encodeBrowserPaths(state.backStacks[1].filter(::isPublicPath)))
                .putString("forward_secondary", encodeBrowserPaths(state.fwdStacks[1].filter(::isPublicPath)))
        } else {
            editor.remove("tabs").remove("active_tab")
                .remove("back_primary").remove("forward_primary")
                .remove("back_secondary").remove("forward_secondary")
        }
        editor.apply()
    }

    fun open(path: String) = navigatePane(0, path, NavMove.PUSH)

    /** Open a persisted SAF tree or a local directory in the active browser pane. */
    fun openLocation(location: StorageLocation, pane: Int = _s.value.activeIdx) {
        val key = location.stableKey()
        if (pane == 1) openSecondary(key) else open(key)
    }

    private fun locationOf(key: String): StorageLocation =
        StorageLocation.fromStableKey(key) ?: StorageLocation.Local(File(key))

    fun activeLocation(): StorageLocation = locationOf(
        if (_s.value.dualPane && _s.value.activePane == 1) _s.value.secondaryDir else _s.value.dir
    )

    /** Change the folder of one pane and keep that pane's back/forward history. */
    private fun navigatePane(pane: Int, path: String, move: NavMove) {
        _s.update { st ->
            val cur = if (pane == 1) st.secondaryDir else st.dir
            val back = st.backStacks[pane]; val fwd = st.fwdStacks[pane]
            val (nb, nf) = when (move) {
                NavMove.PUSH -> if (cur.isBlank() || cur == path) back to fwd else (back + cur).takeLast(50) to emptyList<String>()
                NavMove.BACK -> back.dropLast(1) to (fwd + cur)
                NavMove.FORWARD -> (back + cur) to fwd.dropLast(1)
            }
            val backs = st.backStacks.toMutableList().also { it[pane] = nb }
            val fwds = st.fwdStacks.toMutableList().also { it[pane] = nf }
            val tabIndex = if (pane == 1) 1 else if (st.dualPane) 0 else st.activeTab.coerceIn(0, st.tabs.lastIndex)
            val tabs = updateBrowserTabPath(st.tabs, tabIndex, path)
            if (pane == 1) {
                st.copy(secondaryDir = path, secondarySelected = emptySet(), activePane = 1, backStacks = backs, fwdStacks = fwds, recent = emptySet(), tabs = tabs, activeTab = 1)
            } else {
                st.copy(dir = path, primarySelected = emptySet(), query = "", searching = false, activePane = 0, backStacks = backs, fwdStacks = fwds, recent = emptySet(), tabs = tabs, activeTab = if (st.dualPane) 0 else tabIndex)
            }
        }
        val saved = _s.value
        SettingsStore.updateBrowserSession(saved.dir, saved.secondaryDir, saved.activePane)
        persistSafBrowserSession(saved)
        reload()
    }

    /** Back in the active pane's own folder history (the "<" button). */
    fun goBack() {
        val s = _s.value
        val target = s.backStacks[s.activeIdx].lastOrNull() ?: run { notify("No previous folder"); return }
        navigatePane(s.activeIdx, target, NavMove.BACK)
    }

    /** Forward in the active pane's folder history (the ">" button). */
    fun goForward() {
        val s = _s.value
        val target = s.fwdStacks[s.activeIdx].lastOrNull() ?: run { notify("No next folder"); return }
        navigatePane(s.activeIdx, target, NavMove.FORWARD)
    }

    fun toggleTabMode() {
        val v = !_s.value.tabMode
        SettingsStore.updateDualTabs(v)
        _s.update { it.copy(tabMode = v) }
    }

    /** Re-apply browser defaults only when they were changed in Settings (keeps in-browser toggles otherwise). */
    fun syncDefaults() {
        if (_s.value.tabMode != SettingsStore.dualTabs) _s.update { it.copy(tabMode = SettingsStore.dualTabs) }
        val now = Triple(SettingsStore.showHidden, SettingsStore.defaultSort, SettingsStore.dualPane)
        if (now == applied) return
        applied = now
        _s.update { c -> c.copy(showHidden = now.first, sort = now.second, dualPane = now.third,
            secondaryDir = c.secondaryDir.ifBlank { c.root.ifBlank { c.dir } }) }
        reload()
    }

    fun toggleDualPane() {
        _s.update { current ->
            val enabled = !current.dualPane
            current.copy(dualPane = enabled, activePane = if (enabled) current.activePane else 0, secondaryDir = current.secondaryDir.ifBlank { current.root.ifBlank { current.dir } })
        }
        val saved = _s.value
        SettingsStore.updateDualPane(saved.dualPane)
        SettingsStore.updateBrowserSession(saved.dir, saved.secondaryDir, saved.activePane)
        persistSafBrowserSession(saved)
        reload()
    }

    fun addTab(path: String = _s.value.dir) {
        if (_s.value.dualPane) {
            openSecondary(path)
            return
        }
        _s.update { st ->
            val normalized = path.trimEnd('/').ifEmpty { "/" }
            val existing = st.tabs.indexOfFirst { it.path.trimEnd('/').ifEmpty { "/" } == normalized }
            val tabs = if (existing >= 0) st.tabs else st.tabs + BrowserTab(path)
            val target = if (existing >= 0) existing else tabs.lastIndex
            st.copy(
                tabs = tabs,
                activeTab = target,
                activePane = 0,
                dir = tabs[target].path,
                primarySelected = tabs[target].selected,
                query = "",
                searching = false,
                backStacks = listOf(emptyList(), st.backStacks[1]),
                fwdStacks = listOf(emptyList(), st.fwdStacks[1])
            )
        }
        val saved = _s.value
        SettingsStore.updateBrowserSession(saved.dir, saved.secondaryDir, saved.activePane)
        persistSafBrowserSession(saved)
        reload()
    }

    fun closeTab(index: Int) {
        _s.update { st ->
            if (st.tabs.size <= 1) st else {
                val tabs = st.tabs.toMutableList().also { it.removeAt(index.coerceIn(0, it.lastIndex)) }
                val active = when {
                    st.activeTab > index -> st.activeTab - 1
                    st.activeTab == index -> (index - 1).coerceAtLeast(0).coerceAtMost(tabs.lastIndex)
                    else -> st.activeTab
                }
                val tab = tabs[active]
                st.copy(
                    tabs = tabs,
                    activeTab = active,
                    activePane = 0,
                    dir = tab.path,
                    primarySelected = tab.selected,
                    backStacks = listOf(emptyList(), st.backStacks[1]),
                    fwdStacks = listOf(emptyList(), st.fwdStacks[1])
                )
            }
        }
        val saved = _s.value
        SettingsStore.updateBrowserSession(saved.dir, saved.secondaryDir, saved.activePane)
        persistSafBrowserSession(saved)
        reload()
    }

    fun setActiveTab(index: Int) {
        _s.update { st ->
            val tab = st.tabs.getOrNull(index.coerceIn(0, st.tabs.lastIndex)) ?: return@update st
            st.copy(
                activeTab = index.coerceIn(0, st.tabs.lastIndex),
                activePane = 0,
                dir = tab.path,
                primarySelected = tab.selected,
                query = "",
                searching = false,
                backStacks = listOf(emptyList(), st.backStacks[1]),
                fwdStacks = listOf(emptyList(), st.fwdStacks[1])
            )
        }
        val saved = _s.value
        SettingsStore.updateBrowserSession(saved.dir, saved.secondaryDir, saved.activePane)
        persistSafBrowserSession(saved)
        reload()
    }

    fun setActivePane(pane: Int) {
        _s.update { it.copy(activePane = pane.coerceIn(0, 1)) }
        val saved = _s.value
        SettingsStore.updateBrowserSession(saved.dir, saved.secondaryDir, saved.activePane)
        persistSafBrowserSession(saved)
    }

    fun openSecondary(path: String) = navigatePane(1, path, NavMove.PUSH)

    fun openActive(path: String) {
        if (_s.value.dualPane && _s.value.activePane == 1) openSecondary(path) else open(path)
    }

    fun swapPanes() {
        _s.update { it.copy(dir = it.secondaryDir, secondaryDir = it.dir, primarySelected = it.secondarySelected, secondarySelected = it.primarySelected,
            backStacks = it.backStacks.reversed(), fwdStacks = it.fwdStacks.reversed(), activePane = 1 - it.activePane) }
        val saved = _s.value
        SettingsStore.updateBrowserSession(saved.dir, saved.secondaryDir, saved.activePane)
        persistSafBrowserSession(saved)
        reload()
    }

    private fun activeLocation(s: BrowserState = _s.value): StorageLocation =
        locationOf(if (s.dualPane && s.activePane == 1) s.secondaryDir else s.dir)

    private fun activeDirectory(s: BrowserState = _s.value): File =
        (activeLocation(s) as? StorageLocation.Local)?.directory ?: File("/")

    fun navigateUpActive(): Boolean {
        val s = _s.value
        if (s.selected.isNotEmpty()) { clearSelection(); return true }
        return when (val location = activeLocation(s)) {
            is StorageLocation.Saf -> {
                if (location.relativePath.isNotBlank()) {
                    val parent = location.relativePath.substringBeforeLast('/', "")
                    openLocation(StorageLocation.Saf(location.treeUri, parent), s.activeIdx)
                    true
                } else if (s.dualPane && s.activePane == 1) { setActivePane(0); true } else false
            }
            is StorageLocation.Local -> {
                val current = location.directory
                val root = File(s.root)
                if (current.absolutePath == root.absolutePath) {
                    if (s.dualPane) {
                        val other = File(if (s.activePane == 0) s.secondaryDir else s.dir)
                        if (other.absolutePath != root.absolutePath) { setActivePane(1 - s.activePane); return true }
                    }
                    return false
                }
                val parent = current.parentFile ?: return false
                openLocation(StorageLocation.Local(parent), s.activeIdx)
                true
            }
        }
    }

    /** Go to the parent folder (also leaves the browser root, unlike back). */
    fun goUp() {
        when (val location = activeLocation()) {
            is StorageLocation.Saf -> {
                if (location.relativePath.isBlank()) notify("Already at the selected storage root")
                else openLocation(StorageLocation.Saf(location.treeUri, location.relativePath.substringBeforeLast('/', "")))
            }
            is StorageLocation.Local -> {
                val parent = location.directory.parentFile
                if (parent == null) { notify("Already at the top"); return }
                if (_s.value.root.isNotEmpty() && location.directory.absolutePath == _s.value.root) _s.update { it.copy(root = "/") }
                openActive(parent.absolutePath)
            }
        }
    }

    /** @return false when already at root (caller should leave the browser). */
    fun up(): Boolean {
        val s = _s.value
        if (s.selected.isNotEmpty()) { clearSelection(); return true }
        if (s.searching) { _s.update { it.copy(searching = false, query = "") }; reload(); return true }
        return navigateUpActive()
    }

    private var reloadJob: Job? = null

    fun reload() {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            val thisReload = coroutineContext[kotlinx.coroutines.Job]
            try {
            // Debounce typing in search so we don't walk the disk on every keystroke.
            if (_s.value.searching && _s.value.query.isNotBlank()) delay(120)
            val snapshot = _s.value
            val searchPane = if (snapshot.dualPane && snapshot.activePane == 1) 1 else 0
            val searchActive = snapshot.searching && snapshot.query.isNotBlank()
            _s.update { it.copy(loading = true) }
            val (main, secondary) = coroutineScope {
                val scope = this
                suspend fun load(dir: String, pane: Int): List<FileItem> {
                    val location = locationOf(dir)
                    if (location is StorageLocation.Saf) {
                        val context = appContext ?: return emptyList()
                        return try {
                            if (searchActive && searchPane == pane) {
                                if (snapshot.grep && !isFilenamePattern(snapshot.query)) {
                                    _s.update { it.copy(message = "Content search is not supported by this SAF provider; searching names instead") }
                                }
                                storageLocations.searchSaf(
                                    context, location, snapshot.query.trim(), snapshot.showHidden, snapshot.sort,
                                    SettingsStore.searchMode, snapshot.searchCategory.extensions
                                )
                            } else storageLocations.list(context, location, snapshot.showHidden, snapshot.sort)
                        } catch (error: Exception) {
                            _s.update { it.copy(message = "Storage unavailable: " + (error.message ?: "permission revoked or device disconnected")) }
                            emptyList()
                        }
                    }
                    val local = (location as StorageLocation.Local).directory
                    return if (searchActive && searchPane == pane) {
                        if (snapshot.grep && !isFilenamePattern(snapshot.query)) repo.searchContents(local, snapshot.query, snapshot.showHidden, isActive = { scope.isActive })
                        else repo.search(local, snapshot.query, snapshot.showHidden, SettingsStore.searchMode, SettingsStore.searchAgeMs, snapshot.searchCategory.extensions, snapshot.sort)
                    } else repo.list(local, snapshot.showHidden, snapshot.sort)
                }
                val mainTask = async(Dispatchers.IO) { load(snapshot.dir, 0) }
                val secondaryTask = if (snapshot.dualPane) async(Dispatchers.IO) { load(snapshot.secondaryDir, 1) } else null
                mainTask.await() to (secondaryTask?.await() ?: snapshot.secondaryItems)
            }
            if (main.isEmpty() && !snapshot.searching && locationOf(snapshot.dir) is StorageLocation.Local) {
                val d = (locationOf(snapshot.dir) as StorageLocation.Local).directory
                if (d.isDirectory && d.listFiles() == null) _s.update { it.copy(message = "Permission denied: this folder can't be read") }
            }
            _s.update { current ->
                if (!isBrowserReloadSnapshotCurrent(current, snapshot)) current
                else current.copy(items = main, secondaryItems = secondary)
            }
            } finally {
                // A cancelled/stale scan must never leave the whole browser in a permanent
                // loading state. Only the newest reload owns the loading indicator.
                if (reloadJob === thisReload) _s.update { it.copy(loading = false) }
            }
        }
    }

    /** Jump straight to any absolute path. If it lies outside the current root the root becomes "/" so back-navigation still works. */
    fun jump(raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        val saf = StorageLocation.fromStableKey(text) as? StorageLocation.Saf
        if (saf != null) {
            viewModelScope.launch {
                val context = appContext ?: return@launch notify("Storage context is not ready")
                val valid = withContext(Dispatchers.IO) {
                    SafRepository.persistedTrees(context).contains(Uri.parse(saf.treeUri)) &&
                        SafRepository.findByRelativePath(context, Uri.parse(saf.treeUri), saf.relativePath)?.isDirectory == true
                }
                if (!valid) notify("SAF folder is unavailable or its permission was revoked")
                else openLocation(saf)
            }
            return
        }
        val f = File(text)
        if (!f.exists()) { notify("Path not found"); return }
        if (!f.isDirectory) { notify("Not a folder"); return }
        val target = f.absolutePath
        val r = _s.value.root.trimEnd('/')
        if (r.isNotEmpty() && target != r && !target.startsWith("$r/")) _s.update { it.copy(root = "/") }
        if (!f.canRead()) notify("Folder may not be readable")
        openActive(target)
    }

    fun moveToPrivate(ctx: Context) {
        val selected = _s.value.selected.toList()
        if (selected.any { locationOf(it) is StorageLocation.Saf }) {
            notify("Move from SAF to Private space is not supported yet")
            return
        }
        if (selected.isEmpty()) { notify("Select files first"); return }
        if (selected.size > 50) { notify("Private space move is limited to 50 items so every moved item can be recorded for undo"); return }
        if (!com.kayx.manager.data.storage.PrivateSpace.hasPin(ctx)) { notify("Open Private space on Home and create a PIN first"); return }
        if (!com.kayx.manager.data.storage.PrivateSpace.isUnlocked()) { notify("Unlock Private space before moving files into it"); return }
        val files = selected.map(::File)
        val dst = com.kayx.manager.data.storage.PrivateSpace.dir(ctx)
        val journal = operationJournal ?: return notify("Undo journal is not ready; Private space move was not started")
        val visualActionId = beginFileAction(FileActionKind.MOVE, "Moving to Private space", if (files.size == 1) files.first().name else "${files.size} items")
        viewModelScope.launch {
            var movedCount = 0
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val root = dst.canonicalFile
                    for (source in files) {
                        val canonical = source.canonicalFile
                        require(canonical.exists() && canonical.path != root.path &&
                            !canonical.path.startsWith(root.path.trimEnd(File.separatorChar) + File.separator)) {
                            "A selected item is missing or is already inside Private space: ${source.name}"
                        }
                        val candidate = File(root, source.name)
                        val target = if (candidate.exists()) FileOps.uniqueName(root, source.name) else candidate
                        FileOps.transfer(listOf(source), root, true, Conflict.KEEP_BOTH).getOrThrow()
                        // Commit each completed item immediately. If a later item fails, earlier
                        // moves remain individually undoable instead of becoming unjournaled.
                        journal.recordMoves(listOf(source to target))
                        movedCount++
                    }
                    movedCount
                }
            }
            val count = result.getOrNull()
            if (count != null) {
                finishFileAction(visualActionId, true, "$count item(s) moved")
                FileOperationSounds.play(ctx, FileActionSound.MOVE)
                notify("Moved $count item(s) to Private space · undo available")
            } else {
                val detail = result.exceptionOrNull()?.message ?: "Private space move failed"
                finishFileAction(visualActionId, false, detail)
                notify(if (movedCount > 0) "Moved $movedCount item(s) before failure · undo available for completed items. $detail" else detail)
            }
            _s.update { it.copy(undoAvailable = journal.entries().isNotEmpty()) }
            com.kayx.manager.data.storage.StorageScanner.invalidate()
            repo.invalidateSearchCache()
            reload()
        }
    }

    fun toggleSearch() { _s.update { it.copy(searching = !it.searching, query = "", searchCategory = FileSearchCategory.ALL) }; reload() }
    fun setSearchCategory(category: FileSearchCategory) { _s.update { it.copy(searchCategory = category) }; reload() }
    fun setQuery(q: String) { _s.update { it.copy(query = q) }; reload() }
    fun toggleHidden() { _s.update { it.copy(showHidden = !it.showHidden) }; reload() }
    fun setSort(s: SortBy) { _s.update { it.copy(sort = s) }; reload() }
    private fun updateActiveSelection(transform: (Set<String>) -> Set<String>) = _s.update { st ->
        val secondary = st.dualPane && st.activePane == 1
        val selected = transform(if (secondary) st.secondarySelected else st.primarySelected)
        val tabIndex = if (secondary) 1 else if (st.dualPane) 0 else st.activeTab
        val tabs = updateBrowserTabSelection(st.tabs, tabIndex, selected)
        if (secondary) st.copy(secondarySelected = selected, tabs = tabs)
        else st.copy(primarySelected = selected, tabs = tabs)
    }
    fun toggleSelect(path: String) = updateActiveSelection { if (path in it) it - path else it + path }
    /** Long-press menu: make [pane] active and select only [path] so Copy / Cut / Delete / Zip act on that one item. */
    fun selectOnly(path: String, pane: Int) { setActivePane(pane); updateActiveSelection { setOf(path) } }

    private val swipeAnchor = arrayOfNulls<String>(2)

    /**
     * MT-Manager style swipe selection. The first swipe selects a row and remembers it; a later swipe on another row
     * selects every row between the remembered one and that row (both included) and moves the anchor there.
     * Swiping the anchor row again deselects it.
     */
    fun swipeSelect(path: String, pane: Int) {
        val st = _s.value
        val paths = (if (pane == 1) st.secondaryItems else st.items).map { it.path }
        val sel = if (pane == 1) st.secondarySelected else st.primarySelected
        val to = paths.indexOf(path)
        if (to < 0) return
        val a = swipeAnchor[pane]
        val from = if (a != null && a in sel) paths.indexOf(a) else -1
        val next: Set<String> = when {
            from < 0 -> { swipeAnchor[pane] = if (path in sel) null else path; if (path in sel) sel - path else sel + path }
            from == to -> { swipeAnchor[pane] = null; sel - path }
            else -> { swipeAnchor[pane] = path; sel + paths.subList(minOf(from, to), maxOf(from, to) + 1) }
        }
        _s.update { st ->
            val secondary = pane == 1 && st.dualPane
            val tabIndex = if (secondary) 1 else if (st.dualPane) 0 else st.activeTab
            val tabs = updateBrowserTabSelection(st.tabs, tabIndex, next)
            if (secondary) st.copy(secondarySelected = next, activePane = 1, tabs = tabs)
            else st.copy(primarySelected = next, activePane = 0, tabs = tabs)
        }
    }
    fun selectAll() {
        val st = _s.value
        val paths = (if (st.dualPane && st.activePane == 1) st.secondaryItems else st.items).map { it.path }.toSet()
        updateActiveSelection { paths }
    }
    fun selectPaths(paths: Set<String>) = updateActiveSelection { paths }
    fun clearSelection() = updateActiveSelection { emptySet() }
    private fun clearPaneSelection(pane: Int) = _s.update { st ->
        val secondary = pane == 1 && st.dualPane
        val tabIndex = if (secondary) 1 else if (st.dualPane) 0 else st.activeTab
        val tabs = updateBrowserTabSelection(st.tabs, tabIndex, emptySet())
        if (secondary) st.copy(secondarySelected = emptySet(), tabs = tabs)
        else st.copy(primarySelected = emptySet(), tabs = tabs)
    }
    private suspend fun syncAssistantInventory(sourceKeys: List<String>, destinationKey: String? = null, move: Boolean = false, recursiveDestination: Boolean = false) {
        val context = appContext ?: return
        withContext(Dispatchers.IO) {
            val store = OfflineStorageInventorySnapshotStore(context.filesDir)
            store.syncAfterMutation(context, sourceKeys, destinationKey, move, recursiveDestination)
            StorageScanner.invalidate()
        }
    }

    fun notify(msg: String) = _s.update { it.copy(message = msg) }
    fun consumeMessage() = _s.update { it.copy(message = null) }
    /** Copy a previewed set into an explicitly selected local or persisted SAF destination. */
    fun copyPreviewedFiles(entries: List<OfflineStorageInventory.Entry>, destinationPath: String) =
        transferPreviewedFiles(entries, destinationPath, move = false)

    /** Move is currently restricted to local-to-local transfers with the existing undo journal. */
    fun movePreviewedFiles(entries: List<OfflineStorageInventory.Entry>, destinationPath: String) =
        transferPreviewedFiles(entries, destinationPath, move = true)

    private fun transferPreviewedFiles(
        entries: List<OfflineStorageInventory.Entry>,
        destinationPath: String,
        move: Boolean
    ) {
        val context = appContext
        if (context == null) {
            notify("Storage context is not ready")
            return
        }
        if (entries.isEmpty() || entries.size > OfflineOrganizationPlanner.MAX_FILES_PER_OPERATION) {
            notify("Organization preview is empty or exceeds the 100-file safety limit")
            return
        }
        viewModelScope.launch {
            val validation = withContext(Dispatchers.IO) {
                runCatching {
                    val destinationLocation = StorageLocation.fromStableKey(destinationPath)
                    val safDestination = destinationLocation as? StorageLocation.Saf
                    if (move) require(safDestination == null && entries.none { it.saf }) {
                        "Move is enabled only for local files and local folders. SAF/provider moves stay disabled until provider recovery is verified."
                    }
                    val localDestination = if (safDestination == null) {
                        val requestedLocalDestination = (destinationLocation as? StorageLocation.Local)?.directory ?: File(destinationPath)
                        requestedLocalDestination.canonicalFile.also { destination ->
                            require(destination.isDirectory && destination.canWrite() &&
                                destination.path == requestedLocalDestination.absoluteFile.path) {
                                "Organization destination is unavailable, not writable, or resolves through a symbolic link"
                            }
                        }
                    } else {
                        val tree = Uri.parse(safDestination.treeUri)
                        require(tree in SafRepository.persistedTrees(context) && SafRepository.hasWriteAccess(context, tree)) {
                            "Selected SD-card folder does not have a persisted write grant. Select it again with write access."
                        }
                        SafRepository.findByRelativePath(context, tree, safDestination.relativePath)
                            ?.takeIf { it.isDirectory }
                            ?: error("Selected SD-card destination is unavailable or permission was revoked")
                        null
                    }
                    val sourceKeys = entries.map { entry ->
                        if (entry.saf) {
                            val source = StorageLocation.fromStableKey(entry.key) as? StorageLocation.Saf
                                ?: error("A SAF source key is invalid: ${entry.name}")
                            val tree = Uri.parse(source.treeUri)
                            require(tree in SafRepository.persistedTrees(context)) {
                                "Storage permission was revoked for ${entry.name}. Scan and preview again."
                            }
                            if (safDestination != null && tree == Uri.parse(safDestination.treeUri)) {
                                val sourceParent = source.relativePath.substringBeforeLast('/', "")
                                require(sourceParent != safDestination.relativePath) {
                                    "A source file is already inside the selected destination folder."
                                }
                            }
                            val document = SafRepository.findByRelativePath(context, tree, source.relativePath)
                                ?.takeIf { it.isFile } ?: error("SAF source is unavailable: ${entry.name}")
                            require(document.name == entry.name &&
                                document.length().coerceAtLeast(0L) == entry.size &&
                                document.lastModified() == entry.modified) {
                                "A previewed SAF file changed: ${entry.name}"
                            }
                            context.contentResolver.openFileDescriptor(document.uri, "r")?.use { }
                                ?: error("SAF source is no longer readable: ${entry.name}")
                            entry.key
                        } else {
                            val source = File(entry.path)
                            require(!java.nio.file.Files.isSymbolicLink(source.toPath()) &&
                                source.canonicalFile.path == source.absolutePath && source.isFile && source.canRead() &&
                                source.length() == entry.size && source.lastModified() == entry.modified &&
                                (localDestination == null || source.parentFile?.canonicalPath != localDestination.path)) {
                                "A previewed local file changed or became unavailable: ${entry.name}"
                            }
                            entry.path
                        }
                    }
                    require(sourceKeys.distinct().size == sourceKeys.size) { "The preview contains duplicate source keys" }
                    sourceKeys
                }
            }
            validation.fold(
                onSuccess = { sourceKeys ->
                    startStorageTransfer(
                        sourceKeys,
                        safDestinationKey(destinationPath),
                        cut = move,
                        policy = Conflict.KEEP_BOTH,
                        sourcePane = null,
                        fromClipboard = false
                    )
                },
                onFailure = { error ->
                    notify(error.message ?: "Preview is stale. Run the organize command again.")
                }
            )
        }
    }

    fun copySelected(cut: Boolean) {
        FileOperationSounds.play(appContext, if (cut) FileActionSound.MOVE else FileActionSound.COPY)
        _s.update { st ->
        val picked = st.selected.toList()
        if (st.dualPane && st.activePane == 1) st.copy(clipboard = picked, cut = cut, secondarySelected = emptySet(), message = if (cut) "Cut ${picked.size}" else "Copied ${picked.size}")
        else st.copy(clipboard = picked, cut = cut, primarySelected = emptySet(), message = if (cut) "Cut ${picked.size}" else "Copied ${picked.size}")
        }
    }
    fun clearClipboard() = _s.update { it.copy(clipboard = emptyList()) }

    private fun run(
        op: suspend () -> Result<Unit>,
        ok: String? = null,
        sound: FileActionSound? = null,
        visualActionId: String? = null
    ) = viewModelScope.launch {
        val initial = _s.value
        val sourcePane = if (initial.dualPane && initial.activePane == 1) 1 else 0
        val r = withContext(Dispatchers.IO) { op() }
        visualActionId?.let { finishFileAction(it, r.isSuccess, r.exceptionOrNull()?.message ?: ok ?: "Completed") }
        if (r.isSuccess && sound != null) FileOperationSounds.play(appContext, sound)
        repo.invalidateSearchCache()
        clearPaneSelection(sourcePane)
        _s.update { it.copy(message = r.exceptionOrNull()?.message ?: ok) }
        reload()
    }

    /** Paste the clipboard into the active pane's folder ("single-window" copy/move). */
    fun paste(policy: Conflict? = null) {
        val s = _s.value
        val pending = s.pending
        if (policy != null && pending != null) {
            startStorageTransfer(pending.files, pending.dst, pending.cut, policy, pending.sourcePane, pending.fromClipboard)
            return
        }
        startStorageTransfer(s.clipboard, activeLocation(s).stableKey(), s.cut, policy, null, true)
    }

    /**
     * "Copy ->" / "Move ->": send the active pane's selection straight into the OTHER pane's folder
     * (the confirm dialog shows that folder). No clipboard and no separate paste step.
     */
    fun transferSelectedToOther(cut: Boolean, policy: Conflict? = null) {
        val s = _s.value
        if (!s.dualPane) { notify("Turn on dual pane first"); return }
        startStorageTransfer(s.selected.toList(), s.otherDir, cut, policy, s.activePane, false)
    }

    fun transferSelectedToSaf(treeUri: Uri, cut: Boolean) {
        val selected = _s.value.selected.toList()
        if (selected.isEmpty()) { notify("Select files first"); return }
        startStorageTransfer(selected, StorageLocation.Saf(treeUri.toString(), "").stableKey(), cut, Conflict.KEEP_BOTH, _s.value.activeIdx, false)
    }

    private fun startStorageTransfer(keys: List<String>, destinationKey: String, cut: Boolean, policy: Conflict?, sourcePane: Int?, fromClipboard: Boolean, explicitRetry: Boolean = false) {
        val context = appContext
        if (context == null) { notify("Storage context is not ready"); return }
        if (keys.isEmpty()) { notify("Nothing selected to transfer"); return }
        val destinationLocation = locationOf(destinationKey)
        if (policy == null && destinationLocation is StorageLocation.Local && keys.all { locationOf(it) is StorageLocation.Local }) {
            val sources = keys.map { (locationOf(it) as StorageLocation.Local).directory }
            val conflicts = FileOps.conflicts(sources, destinationLocation.directory)
            if (conflicts.isNotEmpty()) {
                _s.update { it.copy(conflicts = conflicts, pending = PendingTransfer(keys, destinationKey, cut, sourcePane, fromClipboard)) }
                return
            }
        }
        val effectivePolicy = policy ?: Conflict.KEEP_BOTH
        val recoveryStore = transferRecoveryStore ?: run {
            notify("Transfer recovery is unavailable. Reopen the file browser and try again.")
            return
        }
        val operationStore = transferOperationStore ?: run {
            notify("Durable transfer queue is unavailable. Transfer was not started.")
            return
        }
        if (_s.value.transferOperationId != null) {
            notify("Another file transfer is already active.")
            return
        }
        val pendingRecovery = recoveryStore.load()
        if (pendingRecovery != null && (!explicitRetry || pendingRecovery.state == OfflineTransferRecoveryStore.State.RUNNING)) {
            notify("A previous transfer needs review. Inspect source and destination before retrying or acknowledging recovery.")
            return
        }
        val operationId = java.util.UUID.randomUUID().toString()
        val queuedOperation = TransferOperationStore.Operation(
            id = operationId,
            destinationKey = destinationKey,
            moving = cut,
            conflictPolicy = effectivePolicy,
            createdAtMillis = System.currentTimeMillis(),
            state = TransferOperationStore.OperationState.QUEUED,
            items = keys.map { TransferOperationStore.Item(sourceKey = it) }
        )
        if (!operationStore.enqueue(queuedOperation)) {
            notify("Could not save this transfer in the durable queue. Transfer was not started.")
            return
        }
        val recoveryRecord = OfflineTransferRecoveryStore.Record(
            sources = keys, destination = destinationKey, moving = cut,
            conflictPolicy = effectivePolicy, state = OfflineTransferRecoveryStore.State.RUNNING,
            startedAtMillis = queuedOperation.createdAtMillis
        )
        val recoverySaved = if (explicitRetry) recoveryStore.replaceAfterExplicitRetry(recoveryRecord)
            else recoveryStore.begin(recoveryRecord)
        if (!recoverySaved) {
            operationStore.update(queuedOperation.copy(state = TransferOperationStore.OperationState.FAILED))
            notify("Could not safely save transfer recovery metadata. Transfer was not started.")
            return
        }
        val commandStore = transferCommandStore ?: run {
            operationStore.update(queuedOperation.copy(state = TransferOperationStore.OperationState.FAILED))
            recoveryStore.markNeedsReview()
            notify("Transfer controls are unavailable. Transfer was not started.")
            return
        }
        commandStore.clear(operationId)
        val control = FileOps.TransferControl(externalCommand = { commandStore.command(operationId).name })
        val visualActionId = beginFileAction(
            if (cut) FileActionKind.MOVE else FileActionKind.COPY,
            if (cut) "Moving files" else "Copying files",
            if (keys.size == 1) File(keys.first()).name else "${keys.size} selected items"
        )
        _s.update { it.copy(
            conflicts = emptyList(), pending = null, recent = emptySet(),
            transferControl = control, transferOperationId = operationId,
            transferProgress = TransferProgress(0, keys.size, "Queued", cut), retryTransfer = null
        ) }
        try {
            com.kayx.manager.data.filesystem.StorageTransferWorker.enqueue(context, operationId)
        } catch (failure: Throwable) {
            operationStore.update(queuedOperation.copy(state = TransferOperationStore.OperationState.FAILED))
            recoveryStore.markNeedsReview()
            commandStore.clear(operationId)
            finishFileAction(visualActionId, false, failure.message ?: "WorkManager error")
            _s.update { it.copy(transferControl = null, transferOperationId = null, transferProgress = null,
                message = "Could not schedule background transfer: ${failure.message ?: "WorkManager error"}") }
            return
        }
        viewModelScope.launch {
            val manager = androidx.work.WorkManager.getInstance(context)
            val uniqueName = com.kayx.manager.data.filesystem.StorageTransferWorker.UNIQUE_PREFIX + operationId
            while (isActive) {
                val info = withContext(Dispatchers.IO) {
                    manager.getWorkInfosForUniqueWork(uniqueName).get().firstOrNull()
                }
                if (info == null) {
                    delay(300)
                    continue
                }
                val completed = info.progress.getInt(com.kayx.manager.data.filesystem.StorageTransferWorker.KEY_COMPLETED, 0)
                val total = info.progress.getInt(com.kayx.manager.data.filesystem.StorageTransferWorker.KEY_TOTAL, keys.size)
                val currentName = info.progress.getString(com.kayx.manager.data.filesystem.StorageTransferWorker.KEY_CURRENT_NAME) ?: "Transferring"
                val completedBytes = info.progress.getLong(com.kayx.manager.data.filesystem.StorageTransferWorker.KEY_BYTES, 0L)
                val totalBytes = info.progress.getLong(com.kayx.manager.data.filesystem.StorageTransferWorker.KEY_TOTAL_BYTES, 0L)
                if (!info.state.isFinished) {
                    _s.update { current ->
                        if (current.transferOperationId != operationId) current else current.copy(
                            transferProgress = TransferProgress(completed, total, currentName, cut, completedBytes, totalBytes)
                        )
                    }
                    val fraction = if (totalBytes > 0L) completedBytes.toFloat() / totalBytes
                        else if (total > 0) completed.toFloat() / total else 0f
                    updateFileAction(visualActionId, fraction.coerceIn(0f, 1f), currentName)
                    delay(300)
                    continue
                }
                val finalOperation = withContext(Dispatchers.IO) {
                    operationStore.list().firstOrNull { it.id == operationId }
                }
                val failedKeys = finalOperation?.items.orEmpty()
                    .filter { it.state == TransferOperationStore.ItemState.FAILED ||
                        it.state == TransferOperationStore.ItemState.NEEDS_REVIEW }
                    .map { it.sourceKey }
                val finalMessage = info.outputData.getString(com.kayx.manager.data.filesystem.StorageTransferWorker.KEY_MESSAGE)
                    ?: when (finalOperation?.state) {
                        TransferOperationStore.OperationState.COMPLETED -> "Transfer completed"
                        TransferOperationStore.OperationState.CANCELLED -> "Transfer cancelled"
                        TransferOperationStore.OperationState.NEEDS_REVIEW -> "Transfer needs review. Inspect source and destination before retrying."
                        else -> "Transfer failed or was interrupted. Inspect source and destination before retrying."
                    }
                commandStore.clear(operationId)
                val transferSucceeded = info.state == androidx.work.WorkInfo.State.SUCCEEDED &&
                    finalOperation?.state == TransferOperationStore.OperationState.COMPLETED
                finishFileAction(visualActionId, transferSucceeded, finalMessage)
                repo.invalidateSearchCache()
                _s.update { current ->
                    if (current.transferOperationId != operationId) current else current.copy(
                        transferProgress = null, transferControl = null, transferOperationId = null,
                        retryTransfer = if (failedKeys.isNotEmpty()) RetryTransfer(
                            failedKeys, destinationKey, cut, sourcePane, fromClipboard, effectivePolicy
                        ) else null,
                        undoAvailable = operationJournal?.entries()?.isNotEmpty() == true,
                        message = finalMessage
                    )
                }
                if (info.state == androidx.work.WorkInfo.State.SUCCEEDED &&
                    finalOperation?.state == TransferOperationStore.OperationState.COMPLETED) {
                    if (!fromClipboard) clearPaneSelection(sourcePane ?: _s.value.activeIdx)
                    if (cut && fromClipboard) clearClipboard()
                    FileOperationSounds.play(appContext, if (cut) FileActionSound.MOVE else FileActionSound.COPY)
                }
                reload()
                break
            }
        }
    }

    private fun safDestinationKey(destination: String): String =
        (StorageLocation.fromStableKey(destination) as? StorageLocation.Saf)?.stableKey()
            ?: StorageLocation.Local(File(destination).canonicalFile).stableKey()

    fun dismissConflicts() = _s.update { it.copy(conflicts = emptyList(), pending = null) }
    fun transferRecoveryStatus(): String {
        val record = transferRecoveryStore?.load() ?: return "No interrupted transfer is waiting for review."
        val mode = if (record.moving) "Move" else "Copy"
        val state = when (record.state) {
            OfflineTransferRecoveryStore.State.RUNNING -> "Running"
            OfflineTransferRecoveryStore.State.INTERRUPTED -> "Interrupted"
            OfflineTransferRecoveryStore.State.NEEDS_REVIEW -> "Needs review"
        }
        return state + " " + mode + " · " + record.processedItems + "/" + record.totalItems + " item(s) processed before interruption\n" +
            "Destination: " + record.destination + "\nSources: " + record.sources.take(5).joinToString() +
            (if (record.sources.size > 5) " and " + (record.sources.size - 5) + " more" else "") +
            "\nNo automatic retry is offered. Inspect source and destination before starting another transfer."
    }
    fun acknowledgeTransferRecovery() {
        if (transferRecoveryStore?.load()?.state == OfflineTransferRecoveryStore.State.RUNNING) {
            notify("A transfer is still running. Wait for it to finish before acknowledging recovery.")
            return
        }
        transferRecoveryStore?.clear()
        notify("Saved transfer recovery record acknowledged and cleared. No files were changed.")
    }
    fun pauseTransfer() {
        val state = _s.value
        val id = state.transferOperationId ?: return
        val control = state.transferControl ?: return
        if (transferCommandStore?.set(id, TransferCommandStore.Command.PAUSE) != true) {
            notify("Could not persist the pause request; transfer is still running")
            return
        }
        control.pause()
    }
    fun resumeTransfer() {
        val state = _s.value
        val id = state.transferOperationId ?: return
        val control = state.transferControl ?: return
        if (transferCommandStore?.set(id, TransferCommandStore.Command.RUN) != true) {
            notify("Could not persist the resume request; transfer remains paused")
            return
        }
        control.resume()
    }
    fun cancelTransfer() {
        val state = _s.value
        val id = state.transferOperationId ?: return
        val control = state.transferControl ?: return
        if (transferCommandStore?.set(id, TransferCommandStore.Command.CANCEL) != true) {
            notify("Could not persist the cancel request; transfer was not cancelled")
            return
        }
        control.cancel()
    }
    fun retryTransfer() {
        val r = _s.value.retryTransfer ?: return
        // Explicit user action may replace a stale recovery marker, never a running transfer.
        startStorageTransfer(r.files, r.dst, r.cut, r.policy, r.sourcePane, r.fromClipboard, explicitRetry = true)
    }
    fun newFolder(n: String) {
        when (val location = activeLocation()) {
            is StorageLocation.Local -> {
                val visualActionId = beginFileAction(FileActionKind.CREATE, "Creating folder", n)
                viewModelScope.launch {
                val result = withContext(Dispatchers.IO) { repo.createFolder(location.directory, n) }
                finishFileAction(visualActionId, result.isSuccess, result.exceptionOrNull()?.message ?: "Folder created")
                if (result.isSuccess) syncAssistantInventory(emptyList(), location.stableKey())
                val undoRecorded = result.isSuccess && withContext(Dispatchers.IO) {
                    runCatching { operationJournal?.recordCopy(File(location.directory, n)) == true }.getOrDefault(false)
                }
                _s.update { it.copy(undoAvailable = operationJournal?.entries()?.isNotEmpty() == true,
                    message = result.fold({ if (undoRecorded) "Folder created: $n · undo available" else "Folder created: $n · undo history could not be saved" }, { it.message ?: "Could not create folder" })) }
                if (result.isSuccess) FileOperationSounds.play(appContext, FileActionSound.CREATE)
                repo.invalidateSearchCache()
                reload()
                }
            }
            is StorageLocation.Saf -> viewModelScope.launch {
                val context = appContext ?: return@launch notify("Storage context is not ready")
                val visualActionId = beginFileAction(FileActionKind.CREATE, "Creating folder", n)
                val result = withContext(Dispatchers.IO) { SafRepository.createFolder(context, Uri.parse(location.treeUri), location.relativePath, n) }
                if (result != null) syncAssistantInventory(emptyList(), location.stableKey())
                finishFileAction(visualActionId, result != null, if (result != null) "Folder created" else "Could not create folder")
                notify(if (result != null) "Folder created: $n" else "Could not create folder")
                reload()
            }
        }
    }
    fun newFile(n: String) {
        when (val location = activeLocation()) {
            is StorageLocation.Local -> {
                val visualActionId = beginFileAction(FileActionKind.CREATE, "Creating file", n)
                viewModelScope.launch {
                val result = withContext(Dispatchers.IO) { repo.createFile(location.directory, n) }
                finishFileAction(visualActionId, result.isSuccess, result.exceptionOrNull()?.message ?: "File created")
                if (result.isSuccess) syncAssistantInventory(emptyList(), location.stableKey())
                val undoRecorded = result.isSuccess && withContext(Dispatchers.IO) {
                    runCatching { operationJournal?.recordCopy(File(location.directory, n)) == true }.getOrDefault(false)
                }
                _s.update { it.copy(undoAvailable = operationJournal?.entries()?.isNotEmpty() == true,
                    message = result.fold({ if (undoRecorded) "File created: $n · undo available" else "File created: $n · undo history could not be saved" }, { it.message ?: "Could not create file" })) }
                if (result.isSuccess) FileOperationSounds.play(appContext, FileActionSound.CREATE)
                repo.invalidateSearchCache()
                reload()
                }
            }
            is StorageLocation.Saf -> viewModelScope.launch {
                val context = appContext ?: return@launch notify("Storage context is not ready")
                val visualActionId = beginFileAction(FileActionKind.CREATE, "Creating file", n)
                val result = withContext(Dispatchers.IO) { SafRepository.createFile(context, Uri.parse(location.treeUri), location.relativePath, n) }
                if (result != null) syncAssistantInventory(emptyList(), location.stableKey())
                finishFileAction(visualActionId, result != null, if (result != null) "File created" else "Could not create file")
                notify(if (result != null) "File created: $n" else "Could not create file")
                reload()
            }
        }
    }
    fun undoLastOperation() {
        val journal = operationJournal ?: return notify("Undo is not ready")
        val visualActionId = beginFileAction(FileActionKind.UNDO, "Undoing file operation", "Restoring previous file state")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { runInterruptible { journal.undo(appContext) } }
            finishFileAction(visualActionId, result.isSuccess, result.exceptionOrNull()?.message ?: "Undo complete")
            repo.invalidateSearchCache()
            _s.update { it.copy(undoAvailable = journal.entries().isNotEmpty(),
                message = result.fold({ "Undid " + it.kind.name.lowercase() }, { it.message ?: "Undo failed" })) }
            reload()
        }
    }

    fun rename(path: String, n: String) {
        when (val location = locationOf(path)) {
            is StorageLocation.Local -> {
                val source = location.directory
                val destination = File(source.parentFile, n)
                val visualActionId = beginFileAction(FileActionKind.RENAME, "Renaming file", source.name)
                viewModelScope.launch {
                    val result = withContext(Dispatchers.IO) { repo.rename(source, n) }
                    finishFileAction(visualActionId, result.isSuccess, result.exceptionOrNull()?.message ?: "Renamed to $n")
                    if (result.isSuccess) syncAssistantInventory(listOf(path), StorageLocation.Local(source.parentFile ?: source).stableKey(), move = true)
                    val undoRecorded = result.isSuccess && withContext(Dispatchers.IO) {
                        runCatching { requireNotNull(operationJournal) { "Undo journal is unavailable" }.recordRename(source, destination) }.isSuccess
                    }
                    _s.update { it.copy(undoAvailable = operationJournal?.entries()?.isNotEmpty() == true,
                        message = result.fold(
                            { if (undoRecorded) "Renamed to $n · undo available" else "Renamed to $n · undo history could not be saved" },
                            { it.message ?: "Rename failed" }
                        )) }
                    if (result.isSuccess) FileOperationSounds.play(appContext, FileActionSound.RENAME)
                    repo.invalidateSearchCache()
                    if (result.isSuccess) clearSelection()
                    reload()
                }
            }
            is StorageLocation.Saf -> viewModelScope.launch {
                val context = appContext ?: return@launch notify("Storage context is not ready")
                val visualActionId = beginFileAction(FileActionKind.RENAME, "Renaming file", location.relativePath.substringAfterLast('/'))
                val source = location
                val destination = StorageLocation.Saf(location.treeUri,
                    listOf(location.relativePath.substringBeforeLast('/', ""), n).filter { it.isNotBlank() }.joinToString("/"))
                val renamed = withContext(Dispatchers.IO) {
                    val doc = SafRepository.findByRelativePath(context, Uri.parse(source.treeUri), source.relativePath)
                    doc?.let { SafRepository.rename(context, it.uri, n) }
                }
                finishFileAction(visualActionId, renamed != null, if (renamed != null) "Renamed to $n" else "Rename failed")
                if (renamed != null) syncAssistantInventory(listOf(path), StorageLocation.Saf(source.treeUri, source.relativePath.substringBeforeLast('/', "")).stableKey(), move = true)
                val undoRecorded = renamed != null && withContext(Dispatchers.IO) {
                    runCatching { requireNotNull(operationJournal) { "Undo journal is unavailable" }.recordSafRename(source, destination) }.isSuccess
                }
                _s.update { it.copy(undoAvailable = operationJournal?.entries()?.isNotEmpty() == true) }
                if (renamed != null) {
                    clearSelection()
                    FileOperationSounds.play(appContext, FileActionSound.RENAME)
                }
                notify(when {
                    renamed == null -> "Rename failed"
                    undoRecorded -> "Renamed to $n · undo available"
                    else -> "Renamed to $n · undo history could not be saved"
                })
                repo.invalidateSearchCache()
                reload()
            }
        }
    }
    fun zipSelected(name: String) {
        if (_s.value.selected.any { locationOf(it) is StorageLocation.Saf }) { notify("Archive creation from SAF is not supported yet"); return }
        val f = _s.value.selected.map(::File)
        if (f.isEmpty()) { notify("Select files first"); return }
        val n = name.trim().replace('/', '_').ifEmpty { "archive" }.let { if (it.endsWith(".zip", true)) it else "$it.zip" }
        val out = File(activeDirectory(), n)
        val visualActionId = beginFileAction(FileActionKind.ZIP, "Creating ZIP archive", if (f.size == 1) f.first().name else "${f.size} selected items")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { archive.create(f, out) }
            finishFileAction(visualActionId, result.isSuccess, result.exceptionOrNull()?.message ?: "Created $n")
            val undoRecorded = result.isSuccess && withContext(Dispatchers.IO) {
                runCatching { operationJournal?.recordCopy(out) == true }.getOrDefault(false)
            }
            _s.update { it.copy(undoAvailable = operationJournal?.entries()?.isNotEmpty() == true,
                message = result.fold({ if (undoRecorded) "Created $n · undo available" else "Created $n · undo history could not be saved" }, { it.message ?: "Archive creation failed" })) }
            if (result.isSuccess) FileOperationSounds.play(appContext, FileActionSound.SUCCESS)
            repo.invalidateSearchCache()
            reload()
        }
    }
    /**
     * Recycle only verified local extras from SHA-256 duplicate groups. Mixed SAF groups are
     * deliberately skipped because SAF providers do not guarantee a recoverable trash API.
     */
    fun recycleDuplicateCopies(groups: List<OfflineStorageInventory.DuplicateGroup>) {
        val context = appContext ?: return notify("Storage context is not ready")
        val visualActionId = beginFileAction(FileActionKind.DELETE, "Cleaning duplicate files", "${groups.size} duplicate groups")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val extras = ArrayList<File>()
                    val seen = HashSet<String>()
                    for (group in groups) {
                        if (group.entries.size < 2 || group.entries.any { it.saf }) continue
                        val verified = group.entries.map { entry ->
                            val file = File(entry.path)
                            require(!java.nio.file.Files.isSymbolicLink(file.toPath()) &&
                                file.canonicalFile.path == file.absolutePath && file.isFile && file.canRead() &&
                                file.length() == entry.size && file.lastModified() == entry.modified) {
                                "A duplicate changed since review: ${entry.name}. Run the scan again."
                            }
                            val digest = MessageDigest.getInstance("SHA-256")
                            file.inputStream().buffered().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    if (count > 0) digest.update(buffer, 0, count)
                                }
                            }
                            val actual = digest.digest().joinToString("") { "%02x".format(it) }
                            require(actual == group.sha256) { "Duplicate content changed since review: ${entry.name}" }
                            file
                        }
                        verified.drop(1).forEach { file ->
                            require(seen.add(file.canonicalPath)) { "A duplicate path appears in more than one group" }
                            extras += file
                        }
                    }
                    require(extras.isNotEmpty()) { "No recoverable local duplicate copies are available to recycle" }
                    require(extras.size <= 500) { "Recycle at most 500 duplicate copies per undoable batch" }
                    RecycleBin.trashWithEntries(extras).getOrThrow()
                }
            }
            val undoSaved = if (result.isSuccess) withContext(Dispatchers.IO) {
                runCatching { operationJournal?.recordTrashes(result.getOrThrow().map { it.id }) == Unit }.getOrDefault(false)
            } else false
            finishFileAction(visualActionId, result.isSuccess, result.exceptionOrNull()?.message ?: "Moved ${result.getOrNull()?.size ?: 0} duplicates to Recycle Bin")
            _s.update { it.copy(
                undoAvailable = operationJournal?.entries()?.isNotEmpty() == true,
                message = result.fold(
                    { if (undoSaved) "Moved ${it.size} verified duplicate copy/copies to Recycle Bin · batch undo available"
                      else "Moved ${it.size} verified duplicate copy/copies to Recycle Bin · undo record could not be saved; restore from Recycle Bin" },
                    { it.message ?: "Duplicate cleanup failed" }
                )
            ) }
            if (result.isSuccess) FileOperationSounds.play(context, FileActionSound.DELETE)
            repo.invalidateSearchCache()
            reload()
        }
    }

    fun deleteSelected() {
        val keys = _s.value.selected.toList()
        if (keys.all { locationOf(it) is StorageLocation.Local }) {
            val files = keys.map { (locationOf(it) as StorageLocation.Local).directory }
            if (SettingsStore.useRecycleBin) {
                if (files.size > 500) { notify("Trash at most 500 items per undoable batch"); return }
                val pane = _s.value.activeIdx
                val visualActionId = beginFileAction(FileActionKind.DELETE, "Sending files to Recycle Bin", if (files.size == 1) files.first().name else "${files.size} items")
                viewModelScope.launch {
                    val result = withContext(Dispatchers.IO) { runInterruptible { RecycleBin.trashWithEntries(files) } }
                    finishFileAction(visualActionId, result.isSuccess, result.exceptionOrNull()?.message ?: "Moved to Recycle Bin")
                    if (result.isSuccess) syncAssistantInventory(keys, null, move = true)
                    val undoSaved = if (result.isSuccess) withContext(Dispatchers.IO) {
                        runCatching { operationJournal?.recordTrashes(result.getOrThrow().map { it.id }) == Unit }.getOrDefault(false)
                    } else false
                    _s.update { it.copy(undoAvailable = operationJournal?.entries()?.isNotEmpty() == true,
                        message = result.fold(
                            { if (undoSaved) "Moved ${it.size} to recycle bin · batch undo available"
                              else "Moved ${it.size} to recycle bin · undo record could not be saved; restore from Recycle Bin" },
                            { it.message ?: "Recycle-bin operation failed" }
                        )) }
                    if (result.isSuccess) FileOperationSounds.play(appContext, FileActionSound.DELETE)
                    repo.invalidateSearchCache()
                    clearPaneSelection(pane)
                    reload()
                }
            } else {
                val visualActionId = beginFileAction(FileActionKind.DELETE, "Deleting files", if (files.size == 1) files.first().name else "${files.size} items")
                run({
                val result = repo.delete(files)
                if (result.isSuccess) syncAssistantInventory(keys, null, move = true)
                result
                }, "Deleted ${files.size}", FileActionSound.DELETE, visualActionId)
            }
            return
        }
        val visualActionId = beginFileAction(FileActionKind.DELETE, "Deleting selected items", if (keys.size == 1) File(keys.first()).name else "${keys.size} items")
        viewModelScope.launch {
            val context = appContext ?: return@launch finishFileAction(visualActionId, false, "Storage context is not ready")
            val results = withContext(Dispatchers.IO) {
                keys.map { key ->
                    when (val location = locationOf(key)) {
                        is StorageLocation.Local -> runCatching { FileOps.deleteTreeCancellable(location.directory); true }.getOrDefault(false)
                        is StorageLocation.Saf -> {
                            val doc = SafRepository.findByRelativePath(context, Uri.parse(location.treeUri), location.relativePath)
                            doc?.let { SafRepository.delete(context, it.uri) } ?: false
                        }
                    }
                }
            }
            val deletedKeys = keys.filterIndexed { index, _ -> results.getOrNull(index) == true }
            finishFileAction(visualActionId, results.any { it }, "Deleted ${results.count { it }} of ${results.size} items")
            if (deletedKeys.isNotEmpty()) syncAssistantInventory(deletedKeys, null, move = true)
            notify("Deleted ${results.count { it }} of ${results.size} item(s)")
            clearSelection()
            reload()
        }
    }

    // ---- MT-Manager-style extras ----
    fun toggleGrep() { _s.update { it.copy(grep = !it.grep) }; reload() }
    fun invertSelection() {
        val st = _s.value
        val all = (if (st.dualPane && st.activePane == 1) st.secondaryItems else st.items).map { it.path }.toSet()
        updateActiveSelection { all - it }
    }
    fun selectPattern(p: String) {
        val st = _s.value
        val rx = FileOps.globToRegex(p.trim())
        val list = if (st.dualPane && st.activePane == 1) st.secondaryItems else st.items
        val selected = list.filter { rx.matches(it.name) }.map { it.path }.toSet()
        updateActiveSelection { selected }
    }
    fun duplicateSelected() {
        if (_s.value.selected.any { locationOf(it) is StorageLocation.Saf }) { notify("Duplicate is not available for SAF items yet"); return }
        val files = _s.value.selected.map(::File)
        if (files.isEmpty()) { notify("Select files first"); return }
        val journal = operationJournal ?: return notify("Undo journal is not ready")
        val visualActionId = beginFileAction(FileActionKind.DUPLICATE, "Duplicating files", if (files.size == 1) files.first().name else "${files.size} items")
        viewModelScope.launch {
            var completed = 0
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    for (source in files) {
                        require(source.exists()) { "Source not found: ${source.name}" }
                        val target = FileOps.duplicateWithMapping(listOf(source)).getOrThrow().single().second
                        check(journal.recordCopy(target)) { "Duplicate created but its undo record could not be saved: ${source.name}" }
                        completed++
                    }
                }
            }
            finishFileAction(visualActionId, result.isSuccess, result.exceptionOrNull()?.message ?: "Duplicated $completed item(s)")
            _s.update { it.copy(undoAvailable = journal.entries().isNotEmpty(),
                message = if (result.isSuccess) "Duplicated $completed item(s) · undo available"
                    else "Duplicated $completed item(s) before failure · undo available for completed copies. ${result.exceptionOrNull()?.message ?: "Duplicate failed"}") }
            if (completed > 0) FileOperationSounds.play(appContext, FileActionSound.COPY)
            repo.invalidateSearchCache()
            reload()
        }
    }
    fun batchRename(find: String, replace: String, regex: Boolean, start: Int) {
        if (_s.value.selected.any { locationOf(it) is StorageLocation.Saf }) { notify("Batch rename is not available for SAF items yet"); return }
        val f = _s.value.selected.map(::File).sortedBy { it.name.lowercase() }
        if (f.isEmpty()) { notify("Select files first"); return }
        val journal = operationJournal ?: return notify("Undo journal is not ready")
        if (f.size > 50) { notify("Select at most 50 files for batch rename with undo"); return }
        val pane = if (_s.value.dualPane && _s.value.activePane == 1) 1 else 0
        val visualActionId = beginFileAction(FileActionKind.RENAME, "Renaming selected files", "${f.size} items")
        viewModelScope.launch {
            val renamed = withContext(Dispatchers.IO) { FileOps.batchRenameWithMapping(f, find, replace, regex, start) }
            finishFileAction(visualActionId, renamed.isSuccess, renamed.exceptionOrNull()?.message ?: "Renamed ${renamed.getOrNull()?.size ?: 0} items")
            val recorded = if (renamed.isSuccess) withContext(Dispatchers.IO) {
                runCatching { journal.recordRenames(renamed.getOrThrow()); true }.getOrDefault(false)
            } else false
            if (renamed.isSuccess) FileOperationSounds.play(appContext, FileActionSound.RENAME)
            repo.invalidateSearchCache()
            clearPaneSelection(pane)
            _s.update { it.copy(
                undoAvailable = journal.entries().isNotEmpty(),
                message = renamed.fold(
                    { if (recorded) "Renamed ${it.size} item(s) · undo available" else "Renamed ${it.size} item(s) · undo history could not be saved" },
                    { it.message ?: "Batch rename failed" }
                )
            ) }
            reload()
        }
    }
    fun symlink(target: String, name: String) {
        if (activeLocation() is StorageLocation.Saf || locationOf(target) is StorageLocation.Saf) { notify("Symbolic links are not supported by SAF storage"); return }
        run({ runCatching { FileOps.symlink(File(target), File(activeDirectory(), name)) } }, "Symlink created", FileActionSound.CREATE)
    }

    fun extractHere(path: String) {
        if (locationOf(path) is StorageLocation.Saf) { notify("Extracting archives from SAF is not supported yet"); return }
        val visualActionId = beginFileAction(FileActionKind.UNZIP, "Extracting archive", File(path).name)
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { MultiExtract.extract(File(path)) }
            finishFileAction(visualActionId, r.isSuccess, r.exceptionOrNull()?.message ?: "Extracted ${r.getOrNull()?.second ?: 0} files")
            val undoRecorded = r.isSuccess && withContext(Dispatchers.IO) {
                runCatching { operationJournal?.recordCopy(r.getOrThrow().first) == true }.getOrDefault(false)
            }
            if (r.isSuccess) FileOperationSounds.play(appContext, FileActionSound.EXTRACT)
            repo.invalidateSearchCache()
            _s.update { st -> st.copy(
                undoAvailable = operationJournal?.entries()?.isNotEmpty() == true,
                message = r.fold({ p -> if (undoRecorded) "Extracted ${p.second} file(s) → ${p.first.name} · undo available" else "Extracted ${p.second} file(s) → ${p.first.name} · undo history could not be saved" }, { e -> e.message ?: "Extraction failed" })
            ) }
            reload()
        }
    }
    fun alignZip(path: String) {
        if (locationOf(path) is StorageLocation.Saf) { notify("ZIP alignment from SAF is not supported yet"); return }
        viewModelScope.launch {
            val visualActionId = beginFileAction(FileActionKind.ZIP, "Optimizing archive", File(path).name)
            val r = withContext(Dispatchers.IO) { ArchiveEdit.rewrite(File(path)) }
            finishFileAction(visualActionId, r.isSuccess, r.exceptionOrNull()?.message ?: "Archive optimized")
            repo.invalidateSearchCache()
            _s.update { st -> st.copy(message = r.fold({ "Aligned" }, { e -> e.message ?: "Align failed" })) }
            reload()
        }
    }
    fun signApk(ctx: Context, path: String) {
        if (locationOf(path) is StorageLocation.Saf) { notify("APK signing from SAF is not supported yet"); return }
        viewModelScope.launch {
            notify("Signing…")
            val f = File(path)
            val out = FileOps.uniqueName(f.parentFile ?: f, f.nameWithoutExtension + "_signed.apk")
            val r = withContext(Dispatchers.IO) { ApkSignRepo.sign(ctx.applicationContext, f, out) }
            _s.update { st -> st.copy(message = r.fold({ "Signed → ${out.name}" }, { e -> "Sign failed: ${e.message}" })) }
            reload()
        }
    }

    fun convert(ctx: Context, path: String) {
        if (locationOf(path) is StorageLocation.Saf) { notify("Conversion from SAF is not supported yet"); return }
        viewModelScope.launch {
            notify("Converting…")
            val result = withContext(Dispatchers.IO) {
                ExternalOps.convert(ctx.applicationContext, File(path))
            }
            repo.invalidateSearchCache()
            notify(result)
            reload()
        }
    }
}

/** Extension and wildcard expressions always search file names, even if content-search mode is selected. */
private fun isFilenamePattern(raw: String): Boolean {
    val query = raw.trim()
    val dot = query.lastIndexOf('.')
    val extension = query.substringAfterLast('.', "")
    return query.startsWith(".") || '*' in query || '?' in query ||
        (dot > 0 && extension.length in 1..12 && extension.all { it.isLetterOrDigit() })
}
