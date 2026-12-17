package com.kayx.manager

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.ios.KayXPageHeader
import com.kayx.manager.ui.glass.glassBackground
import com.kayx.manager.ui.FileThumb
import com.kayx.manager.data.filesystem.FileOps
import com.kayx.manager.data.filesystem.Conflict
import com.kayx.manager.data.filesystem.RecycleBin
import com.kayx.manager.data.filesystem.ExternalOps
import com.kayx.manager.data.network.openKayXShareHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.Closeable
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.security.MessageDigest
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.coroutineContext

private fun readKayXShareLine(reader: java.io.BufferedReader, limit: Int): String? {
    val line = StringBuilder(minOf(limit, 256))
    while (true) {
        val value = reader.read()
        if (value < 0) return if (line.isEmpty()) null else line.toString()
        if (value == '\n'.code) return line.toString()
        if (value == '\r'.code) continue
        if (line.length >= limit) throw java.io.IOException("KayX Share request header is too long")
        line.append(value.toChar())
    }
}

internal fun calculateKayXShareSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private const val MAX_KAYX_SHARE_FILES = 256
private const val KAYX_SHARE_SESSION_TTL_MS = 10 * 60 * 1000L

private class KayXShareServer(private val files: List<File>, private val onFileSent: (File) -> Unit = {}) {
    private val createdAt = SystemClock.elapsedRealtime()
    // Bind only to the selected Wi-Fi interface. If Wi-Fi is unavailable, keep the
    // dormant socket on loopback rather than exposing a share listener on every interface.
    private val wifiIp = localWifiIp()
    private val server = ServerSocket().apply {
        val bindAddress = wifiIp?.let(InetAddress::getByName) ?: InetAddress.getLoopbackAddress()
        bind(InetSocketAddress(bindAddress, 0), 32)
    }
    private val pool = ThreadPoolExecutor(2, 4, 30L, TimeUnit.SECONDS, ArrayBlockingQueue(16))
    private val token = UUID.randomUUID().toString().replace("-", "")
    val url: String? = wifiIp?.let { "http://$it:${server.localPort}/$token" }

    init {
        pool.execute {
            while (!server.isClosed) runCatching {
                val socket = server.accept()
                try {
                    pool.execute { runCatching { handle(socket) }.onFailure { runCatching { socket.close() } } }
                } catch (_: RejectedExecutionException) {
                    runCatching { socket.close() }
                }
            }
        }
    }

    private fun handle(socket: Socket) = socket.use { s ->
        s.soTimeout = 20_000
        val input = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val requestLine = readKayXShareLine(input, 8 * 1024) ?: return@use
        val request = requestLine.split(' ', limit = 3)
        if (request.size != 3 || request[0] != "GET" || request[2] !in setOf("HTTP/1.0", "HTTP/1.1")) return@use
        val path = request[1].substringBefore('?')
        var headerBytes = 0
        var headerCount = 0
        while (true) {
            val line = readKayXShareLine(input, 4 * 1024) ?: return@use
            headerBytes += line.length + 2
            headerCount++
            if (headerBytes > 16 * 1024 || headerCount > 64) return@use
            if (line.isEmpty()) break
        }
        val out = s.getOutputStream()
        fun respond(status: String, type: String, length: Long, extra: String = "") {
            out.write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: $length\r\n" +
                "X-Content-Type-Options: nosniff\r\n$extra" +
                "Connection: close\r\n\r\n").toByteArray(Charsets.UTF_8))
        }
        when {
            SystemClock.elapsedRealtime() - createdAt >= KAYX_SHARE_SESSION_TTL_MS ->
                respond("410 Gone", "text/plain", 0)
            path == "/$token/list" -> {
                check(files.size <= MAX_KAYX_SHARE_FILES) { "Too many files in KayX Share session" }
                val body = JSONArray(files.map { JSONObject().put("name", it.name).put("size", it.length()) })
                    .toString().toByteArray(Charsets.UTF_8)
                check(body.size <= 1 * 1024 * 1024) { "KayX Share file list exceeds 1 MiB" }
                respond("200 OK", "application/json; charset=utf-8", body.size.toLong())
                out.write(body)
            }
            path.startsWith("/$token/") -> {
                val index = path.removePrefix("/$token/").toIntOrNull()
                val file = index?.let { files.getOrNull(it) }?.takeIf { it.isFile && it.canRead() }
                if (file == null) respond("404 Not Found", "text/plain", 0)
                else {
                    val initialLength = file.length()
                    val sha256 = calculateKayXShareSha256(file)
                    check(file.length() == initialLength) { "File changed while preparing transfer" }
                    val encodedName = Uri.encode(file.name)
                    respond("200 OK", "application/octet-stream", initialLength,
                        "Content-Disposition: attachment; filename*=UTF-8''$encodedName\r\nX-KayX-SHA256: $sha256\r\n")
                    file.inputStream().use { it.copyTo(out, 64 * 1024) }
                    out.flush()
                    onFileSent(file)
                }
            }
            else -> respond("404 Not Found", "text/plain", 0)
        }
        out.flush()
    }

    fun stop() {
        runCatching { server.close() }
        pool.shutdownNow()
    }

    private fun localWifiIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && listOf("wlan", "swlan", "ap").any { prefix -> it.name.startsWith(prefix, true) } }
            .flatMap { it.inetAddresses.asSequence() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()
}

private fun makeShareQr(value: String, size: Int = 640): Bitmap {
    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
    val pixels = IntArray(size * size) { i ->
        if (matrix.get(i % size, i / size)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
}

private fun openShareConnection(uri: Uri, suffix: String) =
    openKayXShareHttp(
        host = requireNotNull(uri.host),
        port = uri.port,
        path = "${uri.path.orEmpty().trimEnd('/')}/$suffix"
    )

private suspend fun receiveKayXShare(link: String, progress: (String) -> Unit, onReceived: (File) -> Unit, onConnection: (Closeable?) -> Unit): List<File> = withContext(Dispatchers.IO) {
    val uri = Uri.parse(link)
    val host = uri.host.orEmpty()
    val token = uri.pathSegments.singleOrNull().orEmpty()
    check(uri.scheme == "http" && uri.port in 1..65535 &&
        host.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) &&
        token.matches(Regex("[a-fA-F0-9]{32}")) &&
        InetAddress.getByName(host).isSiteLocalAddress) { "यह मान्य KayX Share QR नहीं है" }

    val listConnection = openShareConnection(uri, "list")
    onConnection(listConnection)
    val list = try {
        check(listConnection.contentLength in 0..(1L * 1024 * 1024)) { "Sender file list size is invalid or too large" }
        JSONArray(listConnection.body.bufferedReader().use { it.readText() }).also {
            check(it.length() in 1..MAX_KAYX_SHARE_FILES) { "Sender file count is invalid or too large" }
        }
    } finally {
        listConnection.close()
        onConnection(null)
    }

    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "KayX")
    check(dir.isDirectory || dir.mkdirs()) { "Download/KayX folder नहीं बन पाया" }
    val receivedFiles = mutableListOf<File>()
    for (i in 0 until list.length()) {
        coroutineContext.ensureActive()
        val item = list.getJSONObject(i)
        val name = File(item.getString("name")).name
        check(name.isNotBlank() && name != "." && name != "..") { "Sender ने invalid filename भेजा" }
        val total = item.getLong("size")
        check(total >= 0) { "Invalid file size" }
        check(name.length <= 255) { "Sender filename is too long" }
        var target = File(dir, name)
        var suffix = 1
        while (target.exists()) target = File(dir, "(${suffix++}) $name")
        val part = File.createTempFile("kayx-share-", ".part", dir)
        val connection = openShareConnection(uri, i.toString())
        onConnection(connection)
        try {
            check(connection.contentLength == total) { "$name का sender size और response size मेल नहीं खाते" }
            val expectedSha256 = connection.header("X-KayX-SHA256")?.lowercase()
            check(expectedSha256?.matches(Regex("[a-f0-9]{64}")) == true) {
                "$name के लिए sender ने valid SHA-256 checksum नहीं दिया"
            }
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            var shown = -1
            val startedAt = SystemClock.elapsedRealtime()
            var lastUpdate = startedAt
            connection.body.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        digest.update(buffer, 0, count)
                        done += count
                        val percent = (done * 100 / maxOf(total, 1)).toInt().coerceAtMost(100)
                        val now = SystemClock.elapsedRealtime()
                        if (percent != shown || now - lastUpdate >= 500L) {
                            shown = percent
                            lastUpdate = now
                            val elapsedSeconds = maxOf(1L, (now - startedAt) / 1000L)
                            val bytesPerSecond = done / elapsedSeconds
                            val remainingSeconds = if (bytesPerSecond > 0L) ((total - done).coerceAtLeast(0L) / bytesPerSecond) else 0L
                            val speed = if (bytesPerSecond >= 1024L) "${bytesPerSecond / 1024L} KB" else "${bytesPerSecond} B"
                            progress("${i + 1}/${list.length()} · $name · $percent% · $speed/s · ETA ${remainingSeconds}s")
                        }
                    }
                }
            }
            check(done == total) { "$name अधूरी receive हुई" }
            val actualSha256 = digest.digest().joinToString("") { "%02x".format(it) }
            check(actualSha256 == expectedSha256) { "$name का SHA-256 checksum मेल नहीं खाता; corrupted file हटाई गई" }
            check(part.renameTo(target)) { "$name save नहीं हुई" }
            receivedFiles += target
            onReceived(target)
        } finally {
            connection.close()
            onConnection(null)
            part.delete()
        }
    }
    progress("${list.length()} file(s) Download/KayX में save हुईं")
    receivedFiles
}

@Composable
fun WifiShareScreen(selected: List<File>, onBack: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val historyStore = remember(context) { WifiShareHistoryStore(context.applicationContext) }
    // File metadata checks can touch slow removable storage; never perform them during composition.
    val initialFiles by produceState(initialValue = emptyList<File>(), selected) {
        value = withContext(Dispatchers.IO) {
            selected.filter { it.isFile && it.canRead() }.distinctBy { it.absolutePath }
        }
    }
    val selectedFiles = remember { androidx.compose.runtime.mutableStateListOf<File>() }
    val selectedPaths = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    LaunchedEffect(initialFiles) {
        if (initialFiles.isNotEmpty()) {
            selectedFiles.clear()
            selectedFiles.addAll(initialFiles)
            selectedPaths.clear()
            selectedPaths.addAll(initialFiles.map { it.absolutePath })
        }
    }
    val selectedFileSnapshot = selectedFiles.toList()
    val selectedFileSizes by produceState(initialValue = emptyMap<String, Long>(), selectedFileSnapshot) {
        value = withContext(Dispatchers.IO) {
            selectedFileSnapshot.associate { it.absolutePath to it.length() }
        }
    }

    var confirmedFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var retry by remember { mutableIntStateOf(0) }
    var mode by remember { mutableStateOf("receive") }
    var receivedListExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(initialFiles) {
        if (initialFiles.isNotEmpty() && mode == "receive") mode = "send"
    }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var receiveJob by remember { mutableStateOf<Job?>(null) }
    val activeReceiveConnection = remember { AtomicReference<Closeable?>(null) }
    var copied by remember { mutableStateOf(false) }
    val history = remember { androidx.compose.runtime.mutableStateListOf<WifiShareHistoryEntry>() }
    fun refreshHistory() {
        scope.launch {
            val entries = withContext(Dispatchers.IO) { historyStore.list() }
            history.clear()
            history.addAll(entries)
        }
    }
    LaunchedEffect(historyStore) { refreshHistory() }

    val server = remember(confirmedFiles, retry) {
        confirmedFiles.takeIf { it.isNotEmpty() }?.let { files ->
            KayXShareServer(files) { sentFile ->
                runCatching { historyStore.add(sentFile, "sent") }
                scope.launch { refreshHistory() }
            }
        }
    }
    DisposableEffect(server) { onDispose { server?.stop() } }

    var actionEntry by remember { mutableStateOf<WifiShareHistoryEntry?>(null) }
    var renameEntry by remember { mutableStateOf<WifiShareHistoryEntry?>(null) }
    var renameText by remember { mutableStateOf("") }
    var detailsEntry by remember { mutableStateOf<WifiShareHistoryEntry?>(null) }
    var destinationEntry by remember { mutableStateOf<WifiShareHistoryEntry?>(null) }
    var destinationMove by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            busy = true
            status = "Preparing ${uris.size} file(s)…"
            scope.launch {
                try {
                    val copiedFiles = withContext(Dispatchers.IO) {
                        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "KayX/Sent").apply { mkdirs() }
                        uris.map { uri ->
                            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                                ?: uri.lastPathSegment?.substringAfterLast('/') ?: "shared-file"
                            val safe = File(name).name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "shared-file" }
                            val target = FileOps.uniqueName(dir, safe)
                            try {
                                context.contentResolver.openInputStream(uri)?.use { input ->
                                    target.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                                } ?: error("Cannot read $name")
                                target
                            } catch (error: Exception) { target.delete(); throw error }
                        }
                    }
                    copiedFiles.forEach { file ->
                        if (selectedFiles.none { it.absolutePath == file.absolutePath }) selectedFiles.add(file)
                        if (file.absolutePath !in selectedPaths) selectedPaths.add(file.absolutePath)
                    }
                    status = "${copiedFiles.size} file(s) added to selection"
                } catch (error: Exception) {
                    status = error.message ?: "Could not prepare selected files"
                } finally { busy = false }
            }
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val link = result.contents ?: return@rememberLauncherForActivityResult
        if (busy) return@rememberLauncherForActivityResult
        busy = true
        status = "Connecting to sender…"
        receiveJob = scope.launch {
            try {
                val received = receiveKayXShare(link, progress = { status = it }, onReceived = {
                    historyStore.add(it, "received")
                }, onConnection = { activeReceiveConnection.set(it) })
                refreshHistory()
                status = "${received.size} file(s) received successfully"
            } catch (cancelled: CancellationException) {
                status = "Receive cancelled; incomplete temporary file removed"
                throw cancelled
            } catch (error: Exception) {
                status = if (receiveJob?.isCancelled == true) {
                    "Receive cancelled; incomplete temporary file removed"
                } else {
                    error.message ?: "Receive failed"
                }
            } finally {
                busy = false
                receiveJob = null
            }
        }
    }

    val handleShareBack: () -> Unit = { if (mode != "send") mode = "send" else onBack() }
    BackHandler(onBack = handleShareBack)
    Column(
        Modifier.fillMaxSize().glassBackground().statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        KayXPageHeader(
            title = "KayX Share",
            eyebrow = "LOCAL TRANSFER",
            subtitle = "Send • Receive • Transfer library",
            modifier = Modifier,
            leading = {
                IconButton(onClick = handleShareBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            },
            actions = {
                Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Wifi, MaterialTheme.colorScheme.primary,
                        size = 44.dp, contentDescription = "Wi-Fi Share")
                }
            }
        )

        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
            Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf("send" to "Send", "receive" to "Receive", "history" to "History").forEach { (key, label) ->
                    val active = mode == key
                    val tabColor by animateColorAsState(if (active) MaterialTheme.colorScheme.primary.copy(alpha = .94f) else Color.Transparent, animationSpec = tween(180), label = "share-tab-$key")
                    Box(
                        Modifier.weight(1f).heightIn(min = 48.dp).background(tabColor, RoundedCornerShape(16.dp))
                            .clickable(enabled = !busy, role = Role.Button) { mode = key }
                            .padding(horizontal = 5.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(if (key == "history") "$label ${history.size}" else label,
                            color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        if (mode == "send") {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Choose files to send", style = MaterialTheme.typography.titleLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                    Text("Select each file first. Nothing is shared until you tap Send.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    if (selectedFiles.isEmpty()) {
                        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Select files")
                        }
                    } else {
                        selectedFiles.forEach { file ->
                            val checked = file.absolutePath in selectedPaths
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked, onCheckedChange = { value ->
                                    if (value && file.absolutePath !in selectedPaths) selectedPaths.add(file.absolutePath)
                                    if (!value) selectedPaths.remove(file.absolutePath)
                                })
                                FileThumb(file.absolutePath, size = 52.dp)
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(file.name, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                                    val size = selectedFileSizes[file.absolutePath]
                                    Text(size?.let { android.text.format.Formatter.formatShortFileSize(context, it) } ?: "Checking size…",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                                }
                                IconButton(onClick = {
                                    selectedFiles.remove(file)
                                    selectedPaths.remove(file.absolutePath)
                                }) { Icon(Icons.Default.Close, contentDescription = "Remove from selection") }
                            }
                        }
                    }
                    OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Add more files")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = {
                                confirmedFiles = emptyList()
                                selectedPaths.clear()
                                status = "Selection cancelled"
                            },
                            modifier = Modifier.weight(1f), enabled = !busy
                        ) { Text("Cancel") }
                        Button(
                            onClick = {
                                val filesToCheck = selectedFiles.toList()
                                val pathsToSend = selectedPaths.toSet()
                                busy = true
                                scope.launch {
                                    val chosen = withContext(Dispatchers.IO) {
                                        filesToCheck.filter { it.absolutePath in pathsToSend && it.isFile && it.canRead() }
                                    }
                                    if (chosen.isEmpty()) status = "Select at least one readable file"
                                    else if (chosen.size > MAX_KAYX_SHARE_FILES) {
                                        status = "एक session में अधिकतम $MAX_KAYX_SHARE_FILES files भेज सकते हैं"
                                    } else {
                                        confirmedFiles = chosen
                                        copied = false
                                        retry++
                                        status = "${chosen.size} file(s) ready. Scan QR on the receiving device."
                                    }
                                    busy = false
                                }
                            },
                            modifier = Modifier.weight(1f), enabled = !busy && selectedPaths.isNotEmpty()
                        ) { Icon(Icons.Default.Send, null); Spacer(Modifier.width(6.dp)); Text("Send") }
                    }
                }
            }

            if (confirmedFiles.isNotEmpty()) {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Ready to receive", style = MaterialTheme.typography.titleLarge)
                        val shareUrl = server?.url
                        if (shareUrl == null) {
                            Text("Wi-Fi / hotspot address not detected. Connect both phones to the same local network.",
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = { retry++ }) { Icon(Icons.Default.Refresh, null); Text("Retry") }
                        } else {
                            val qrBitmap = remember(shareUrl) { makeShareQr(shareUrl).asImageBitmap() }
                            Box(Modifier.size(232.dp).background(Color.White, RoundedCornerShape(18.dp)).padding(8.dp)) {
                                Image(qrBitmap, "KayX Share pairing QR code", Modifier.fillMaxSize())
                            }
                            Text("${confirmedFiles.size} selected files · QR expires in 10 minutes",
                                color = Color(0xFF76E3B6), style = MaterialTheme.typography.labelLarge)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    clipboard.setPrimaryClip(ClipData.newPlainText("KayX Share link", shareUrl))
                                    copied = true
                                }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.ContentCopy, null); Spacer(Modifier.width(5.dp)); Text(if (copied) "Copied" else "Copy link")
                                }
                                OutlinedButton(onClick = {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, "Receive files with KayX Share: $shareUrl")
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share KayX link"))
                                }, modifier = Modifier.weight(1f)) {
                                    Icon(Icons.Default.Share, null); Spacer(Modifier.width(5.dp)); Text("Share link")
                                }
                            }
                            OutlinedButton(onClick = { retry++; copied = false; status = "New sharing QR generated" },
                                modifier = Modifier.fillMaxWidth()) { Text("Regenerate QR") }
                            OutlinedButton(onClick = { confirmedFiles = emptyList(); status = "Sending session stopped" },
                                modifier = Modifier.fillMaxWidth()) { Text("Stop sharing") }
                        }
                    }
                }
            }
        }

        if (mode == "receive") {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp)) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(70.dp).background(
                        Brush.linearGradient(listOf(Color(0xFF16BFA4), Color(0xFF2879D9))), RoundedCornerShape(24.dp)
                    ), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Download, null, tint = Color.White, modifier = Modifier.size(34.dp))
                    }
                    Text("Receive files", style = MaterialTheme.typography.titleLarge)
                    Text("Scan the sender's KayX QR code. Files are saved in Download/KayX and added to Transfer History.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Button(enabled = !busy, onClick = {
                        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Scan the sender's KayX Share QR").setBeepEnabled(false))
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(8.dp))
                        Text(if (busy) "Receiving…" else "Scan QR & Receive")
                    }
                    if (busy) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        OutlinedButton(
                            onClick = {
                                status = "Cancelling receive…"
                                activeReceiveConnection.getAndSet(null)?.close()
                                receiveJob?.cancel()
                            },
                            enabled = receiveJob?.isActive == true,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Cancel receive") }
                    }
                    if (status.isNotBlank()) Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall)
                }
            }
            val received = history.filter { it.direction == "received" }
            if (received.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().animateContentSize()) {
                    Row(
                        Modifier.fillMaxWidth().clickable { receivedListExpanded = !receivedListExpanded }
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Recently received", style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (receivedListExpanded) "${received.size} files" else "Showing ${minOf(2, received.size)} of ${received.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            if (receivedListExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                            contentDescription = if (receivedListExpanded) "Collapse received files" else "Expand received files",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    (if (receivedListExpanded) received else received.take(2)).forEach { entry ->
                        WifiShareHistoryRow(context, entry, onOpen = {
                            val file = File(entry.path)
                            if (file.isFile) ExternalOps.openWith(context, file) else status = "This file is no longer at its saved location"
                        }, onMore = { actionEntry = entry })
                    }
                }
            }
        }

        if (mode == "history") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Transfer history", style = MaterialTheme.typography.titleLarge)
                    Text("Tap a file to open it. Use More for file actions.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { refreshHistory() }) { Icon(Icons.Default.Refresh, null); Text("Refresh") }
            }
            if (history.isEmpty()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(34.dp))
                        Text("No transfers yet", style = MaterialTheme.typography.titleMedium)
                        Text("Sent and received files will appear here.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            } else {
                history.forEach { entry ->
                    WifiShareHistoryRow(context, entry, onOpen = {
                        scope.launch {
                            val file = withContext(Dispatchers.IO) { File(entry.path).takeIf { it.isFile } }
                            if (file != null) ExternalOps.openWith(context, file)
                            else status = "File is missing from its recorded location"
                        }
                    }, onMore = { actionEntry = entry })
                }
            }
        }

        if (status.isNotBlank() && mode != "receive") Text(status, color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall)
        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Wifi, null, tint = Color(0xFF70D9FF), modifier = Modifier.size(24.dp))
                Column(Modifier.padding(start = 10.dp)) {
                    Text("Same Wi-Fi or hotspot", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text("Both devices must be on the same local network. Internet is not required.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                    Text("Security: local sharing currently uses HTTP, not encryption. Use a trusted private Wi-Fi/hotspot and stop sharing when finished. Anyone who obtains the QR/link on that network may access the selected files until the 10-minute session expires.",
                        color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }

    actionEntry?.let { entry ->
        val actionFileAvailable by produceState(initialValue = false, entry.path) {
            value = withContext(Dispatchers.IO) { File(entry.path).isFile }
        }
        AlertDialog(
            onDismissRequest = { actionEntry = null },
            title = { Text(entry.name, maxLines = 2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(if (actionFileAvailable) "File available" else "File not found at saved path",
                        color = if (actionFileAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    Text("Choose an action")
                }
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = {
                        val path = entry.path
                        actionEntry = null
                        scope.launch {
                            val file = withContext(Dispatchers.IO) { File(path).takeIf { it.isFile } }
                            if (file != null) ExternalOps.openWith(context, file)
                            else status = "File is missing from its recorded location"
                        }
                    }) { Text("Open") }
                    TextButton(onClick = { detailsEntry = entry; actionEntry = null }) { Text("File details") }
                    TextButton(onClick = {
                        renameEntry = entry; renameText = File(entry.path).name; actionEntry = null
                    }) { Text("Rename") }
                    TextButton(onClick = { destinationEntry = entry; destinationMove = false; actionEntry = null }) { Text("Copy to…") }
                    TextButton(onClick = { destinationEntry = entry; destinationMove = true; actionEntry = null }) { Text("Move to…") }
                    TextButton(onClick = {
                        val file = File(entry.path); actionEntry = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { RecycleBin.trash(listOf(file)) }
                            status = result.fold({ "Moved to KayX Recycle Bin" }, { "Delete failed: ${it.message}" })
                            refreshHistory()
                        }
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    TextButton(onClick = {
                        val id = entry.id
                        actionEntry = null
                        scope.launch {
                            withContext(Dispatchers.IO) { historyStore.remove(id) }
                            refreshHistory()
                        }
                    }) { Text("Remove from history") }
                }
            },
            dismissButton = { TextButton(onClick = { actionEntry = null }) { Text("Close") } }
        )
    }

    renameEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { renameEntry = null },
            title = { Text("Rename file") },
            text = { OutlinedTextField(value = renameText, onValueChange = { renameText = it },
                singleLine = true, label = { Text("New file name") }) },
            confirmButton = {
                TextButton(onClick = {
                    val source = File(entry.path)
                    val clean = File(renameText).name
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            val target = File(source.parentFile, clean)
                            when {
                                clean.isBlank() || clean in setOf(".", "..") || target.exists() ->
                                    "Invalid name or destination already exists"
                                source.renameTo(target) -> {
                                    historyStore.updatePath(entry.id, target)
                                    "Renamed to ${target.name}"
                                }
                                else -> "Rename failed"
                            }
                        }
                        status = result
                        if (result.startsWith("Renamed to ")) {
                            refreshHistory()
                            renameEntry = null
                        }
                    }
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { renameEntry = null }) { Text("Cancel") } }
        )
    }

    detailsEntry?.let { entry ->
        val fileDetails by produceState(initialValue = Triple(false, entry.size, 0L), entry.path) {
            value = withContext(Dispatchers.IO) {
                val file = File(entry.path)
                val exists = file.isFile
                Triple(exists, if (exists) file.length() else entry.size, if (exists) file.lastModified() else 0L)
            }
        }
        AlertDialog(
            onDismissRequest = { detailsEntry = null },
            title = { Text("File details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(entry.name, style = MaterialTheme.typography.titleMedium)
                    Text("Path: ${entry.path}", style = MaterialTheme.typography.bodySmall)
                    Text("Size: ${android.text.format.Formatter.formatShortFileSize(context, fileDetails.second)}")
                    Text("Modified: ${if (fileDetails.first) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(fileDetails.third)) else "Unavailable"}")
                    Text("Transfer: ${entry.direction.replaceFirstChar { it.uppercase() }}")
                    Text("Date: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(entry.timestamp))}")
                    Text("Status: ${if (fileDetails.first) "Available" else "Missing"}")
                }
            },
            confirmButton = { TextButton(onClick = { detailsEntry = null }) { Text("Close") } }
        )
    }

    destinationEntry?.let { entry ->
        ShareDestinationPicker(
            initial = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            onDismiss = { destinationEntry = null },
            onChoose = { destination ->
                val source = File(entry.path)
                val moving = destinationMove
                destinationEntry = null
                scope.launch {
                    try {
                        val target = withContext(Dispatchers.IO) {
                            require(source.parentFile?.canonicalPath != destination.canonicalPath) {
                                "Source is already in this folder"
                            }
                            val planned = FileOps.uniqueName(destination, source.name)
                            FileOps.transfer(listOf(source), destination, moving, Conflict.KEEP_BOTH).getOrThrow()
                            planned
                        }
                        if (moving) historyStore.updatePath(entry.id, target) else historyStore.add(target, entry.direction)
                        refreshHistory()
                        status = if (moving) "File moved" else "File copied"
                    } catch (error: Exception) {
                        status = "Transfer failed: ${error.message}"
                    }
                }
            }
        )
    }
}

@Composable
private fun WifiShareHistoryRow(
    context: Context,
    entry: WifiShareHistoryEntry,
    onOpen: () -> Unit,
    onMore: () -> Unit
) {
    val fileAvailable by produceState(initialValue = false, entry.path) {
        value = withContext(Dispatchers.IO) { File(entry.path).isFile }
    }
    GlassCard(Modifier.fillMaxWidth().clickable(onClick = onOpen), shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            FileThumb(entry.path, size = 58.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(entry.name, maxLines = 1, style = MaterialTheme.typography.titleSmall)
                Text("${entry.direction.replaceFirstChar { it.uppercase() }} · ${android.text.format.Formatter.formatShortFileSize(context, entry.size)}",
                    maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(entry.timestamp)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                if (!fileAvailable) Text("File unavailable", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall)
            }
            IconButton(onClick = onMore) { Icon(Icons.Default.MoreVert, contentDescription = "File actions") }
        }
    }
}

@Composable
private fun ShareDestinationPicker(
    initial: File,
    onDismiss: () -> Unit,
    onChoose: (File) -> Unit
) {
    var current by remember { mutableStateOf(initial) }
    var folders by remember { mutableStateOf<List<File>>(emptyList()) }
    var parentFolder by remember { mutableStateOf<File?>(null) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(current) {
        loading = true
        val requestedDirectory = current
        val snapshot = withContext(Dispatchers.IO) {
            val resolved = requestedDirectory.takeIf { it.isDirectory } ?: Environment.getExternalStorageDirectory()
            val children = resolved.listFiles()
                ?.filter { it.isDirectory && !it.isHidden }
                ?.sortedBy { it.name.lowercase() }
                .orEmpty()
            val parent = resolved.parentFile?.takeIf { it.isDirectory }
            Triple(resolved, children, parent)
        }
        current = snapshot.first
        folders = snapshot.second
        parentFolder = snapshot.third
        loading = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose destination") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(current.absolutePath, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { parentFolder?.let { current = it } },
                        enabled = !loading && parentFolder != null) { Text("Up") }
                    Button(onClick = { onChoose(current) }, enabled = !loading) { Text("Choose here") }
                }
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                    if (loading) {
                        Text("Loading folders…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (folders.isEmpty()) {
                        Text("No subfolders", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else folders.take(80).forEach { folder ->
                        TextButton(onClick = { current = folder }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Folder, null); Spacer(Modifier.width(8.dp))
                            Text(folder.name, modifier = Modifier.weight(1f), maxLines = 1)
                            Icon(Icons.Default.ChevronRight, null)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
