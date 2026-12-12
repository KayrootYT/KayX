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
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.glass.glassBackground
import com.kayx.manager.ui.FileThumb
import com.kayx.manager.data.filesystem.FileOps
import com.kayx.manager.data.filesystem.Conflict
import com.kayx.manager.data.filesystem.RecycleBin
import com.kayx.manager.data.filesystem.ExternalOps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.coroutines.coroutineContext

private class KayXShareServer(private val files: List<File>, private val onFileSent: (File) -> Unit = {}) {
    private val server = ServerSocket(0)
    private val pool = Executors.newCachedThreadPool()
    private val token = UUID.randomUUID().toString().replace("-", "")
    val url: String? = localWifiIp()?.let { "http://$it:${server.localPort}/$token" }

    init {
        pool.execute {
            while (!server.isClosed) runCatching {
                val socket = server.accept()
                pool.execute { runCatching { handle(socket) } }
            }
        }
    }

    private fun handle(socket: Socket) = socket.use { s ->
        s.soTimeout = 20_000
        val input = s.getInputStream().bufferedReader()
        val request = input.readLine()?.split(" ") ?: return@use
        if (request.size < 2 || request[0] != "GET") return@use
        val path = request[1].substringBefore('?')
        while (!input.readLine().isNullOrEmpty()) Unit
        val out = s.getOutputStream()
        fun respond(status: String, type: String, length: Long, extra: String = "") {
            out.write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: $length\r\n" +
                "X-Content-Type-Options: nosniff\r\n$extra" +
                "Connection: close\r\n\r\n").toByteArray(Charsets.UTF_8))
        }
        when {
            path == "/$token/list" -> {
                val body = JSONArray(files.map { JSONObject().put("name", it.name).put("size", it.length()) })
                    .toString().toByteArray(Charsets.UTF_8)
                respond("200 OK", "application/json; charset=utf-8", body.size.toLong())
                out.write(body)
            }
            path.startsWith("/$token/") -> {
                val index = path.removePrefix("/$token/").toIntOrNull()
                val file = index?.let { files.getOrNull(it) }?.takeIf { it.isFile && it.canRead() }
                if (file == null) respond("404 Not Found", "text/plain", 0)
                else {
                    val encodedName = Uri.encode(file.name)
                    respond("200 OK", "application/octet-stream", file.length(),
                        "Content-Disposition: attachment; filename*=UTF-8''$encodedName\r\n")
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

private fun openShareConnection(url: String): HttpURLConnection =
    (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 10_000
        readTimeout = 20_000
        instanceFollowRedirects = false
        setRequestProperty("Connection", "close")
        connect()
        check(responseCode == HttpURLConnection.HTTP_OK) { "Sender से connect नहीं हुआ (HTTP $responseCode)" }
    }

private suspend fun receiveKayXShare(link: String, progress: (String) -> Unit): List<File> = withContext(Dispatchers.IO) {
    val uri = Uri.parse(link)
    val host = uri.host.orEmpty()
    val token = uri.pathSegments.singleOrNull().orEmpty()
    check(uri.scheme == "http" && uri.port in 1..65535 &&
        host.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) &&
        token.matches(Regex("[a-fA-F0-9]{32}")) &&
        InetAddress.getByName(host).isSiteLocalAddress) { "यह मान्य KayX Share QR नहीं है" }

    val listConnection = openShareConnection("$link/list")
    val list = try {
        JSONArray(listConnection.inputStream.bufferedReader().use { it.readText() })
    } finally { listConnection.disconnect() }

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
        var target = File(dir, name)
        var suffix = 1
        while (target.exists()) target = File(dir, "(${suffix++}) $name")
        val part = File.createTempFile("kayx-share-", ".part", dir)
        val connection = openShareConnection("$link/$i")
        try {
            var done = 0L
            var shown = -1
            val startedAt = SystemClock.elapsedRealtime()
            var lastUpdate = startedAt
            connection.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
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
            check(part.renameTo(target)) { "$name save नहीं हुई" }
            receivedFiles += target
        } finally {
            connection.disconnect()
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
    val initialFiles = remember(selected) { selected.filter { it.isFile && it.canRead() }.distinctBy { it.absolutePath } }
    val selectedFiles = remember { androidx.compose.runtime.mutableStateListOf<File>().apply { addAll(initialFiles) } }
    val pickerCopies = remember { androidx.compose.runtime.mutableStateListOf<File>() }
    DisposableEffect(Unit) { onDispose { pickerCopies.forEach { it.delete() } } }
    val shareFiles = selectedFiles.toList()
    var retry by remember { mutableIntStateOf(0) }
    val server = remember(shareFiles, retry) { shareFiles.takeIf { it.isNotEmpty() }?.let(::KayXShareServer) }
    DisposableEffect(server) { onDispose { server?.stop() } }
    var mode by remember { mutableStateOf(if (shareFiles.isNotEmpty()) "send" else "receive") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            busy = true
            status = "Preparing \${uris.size} file(s)…"
            scope.launch {
                try {
                    val copiedFiles = withContext(Dispatchers.IO) {
                        val dir = File(context.cacheDir, "wifi-share-outgoing").apply { mkdirs() }
                        uris.map { uri ->
                            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                                ?: uri.lastPathSegment?.substringAfterLast('/') ?: "shared-file"
                            val safe = File(name).name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "shared-file" }
                            val target = File.createTempFile("out-", "-$safe", dir)
                            try {
                                context.contentResolver.openInputStream(uri)?.use { input ->
                                    target.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
                                } ?: error("Cannot read $name")
                                target
                            } catch (error: Exception) { target.delete(); throw error }
                        }
                    }
                    pickerCopies.addAll(copiedFiles)
                    selectedFiles.addAll(copiedFiles)
                    status = "\${copiedFiles.size} file(s) ready to share"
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
        scope.launch {
            try {
                receiveKayXShare(link) { status = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status = error.message ?: "Receive failed"
            } finally { busy = false }
        }
    }

    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().glassBackground().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Column(Modifier.weight(1f)) {
                Text("KayX Share", style = MaterialTheme.typography.headlineSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text("Fast • Local • No internet required", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(Modifier.size(42.dp).background(Color(0xFF1A4260), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Wifi, null, tint = Color(0xFF70D9FF), modifier = Modifier.size(22.dp))
            }
        }

        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
            Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("send" to "Send", "receive" to "Receive").forEach { (key, label) ->
                    val active = mode == key
                    Box(
                        Modifier.weight(1f).background(
                            if (active) Brush.horizontalGradient(listOf(Color(0xFF1A9CEB), Color(0xFF4765F5)))
                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)),
                            RoundedCornerShape(18.dp)
                        ).clickable { mode = key }.padding(vertical = 13.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(if (key == "send") Icons.Default.Send else Icons.Default.Download, null,
                                tint = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(label, color = if (active) Color.White else Color(0xFFB6C5D8),
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(mode == "send") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(64.dp).background(
                            Brush.linearGradient(listOf(Color(0xFF27C7E8), Color(0xFF4265F5))), RoundedCornerShape(22.dp)
                        ), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Send, null, tint = Color.White, modifier = Modifier.size(30.dp))
                        }
                        Text("Send files instantly", style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("Select multiple files, then scan this QR from the receiving phone.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        if (shareFiles.isEmpty()) {
                            OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy,
                                modifier = Modifier.fillMaxWidth()) {
                                Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(8.dp)); Text("Choose files")
                            }
                        } else {
                            val shareUrl = server?.url
                            if (shareUrl == null) {
                                Text("Wi-Fi / hotspot not detected. Connect both phones to the same network.",
                                    color = Color(0xFFFFB5A9), style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(onClick = { retry++ }) { Text("Retry connection") }
                            } else {
                                val qrBitmap = remember(shareUrl) { makeShareQr(shareUrl).asImageBitmap() }
                                Box(Modifier.size(252.dp).background(Color.White, RoundedCornerShape(20.dp)).padding(8.dp),
                                    contentAlignment = Alignment.Center) {
                                    Image(qrBitmap, "KayX Share pairing QR code", Modifier.fillMaxSize())
                                }
                                Text("Ready to receive · \${shareFiles.size} file(s)",
                                    color = Color(0xFF76E3B6), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = {
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        clipboard.setPrimaryClip(ClipData.newPlainText("KayX Share link", shareUrl))
                                        copied = true
                                    }, modifier = Modifier.weight(1f)) {
                                        Icon(if (copied) Icons.Default.CheckCircle else Icons.Default.ContentCopy, null)
                                        Spacer(Modifier.width(6.dp)); Text(if (copied) "Copied" else "Copy link")
                                    }
                                    OutlinedButton(onClick = {
                                        val intent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "Receive files with KayX Share: $shareUrl")
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Share KayX link"))
                                    }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Share, null); Spacer(Modifier.width(6.dp)); Text("Share link")
                                    }
                                }
                                Text("Keep this screen open while files are being received.",
                                    color = Color(0xFF9EB7D2), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Files to send", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Text("\${shareFiles.size} selected", color = Color(0xFF9EB7D2), style = MaterialTheme.typography.labelSmall)
                        }
                        shareFiles.forEachIndexed { index, file ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                Box(Modifier.size(38.dp).background(Color(0xFF24466B), RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.FolderOpen, null, tint = Color(0xFF8EDBFF))
                                }
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text(file.name, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
                                    Text(android.text.format.Formatter.formatShortFileSize(context, file.length()),
                                        color = Color(0xFF9EB7D2), style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(onClick = { selectedFiles.remove(file) }) { Text("Remove") }
                            }
                            if (index != shareFiles.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .35f))
                        }
                        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Add more files")
                        }
                    }
                }
            }
        }

        AnimatedVisibility(mode == "receive") {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(76.dp).background(
                            Brush.linearGradient(listOf(Color(0xFF16BFA4), Color(0xFF2879D9))), RoundedCornerShape(26.dp)
                        ), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Download, null, tint = Color.White, modifier = Modifier.size(36.dp))
                        }
                        Text("Receive files", style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        Text("Scan the sender's KayX QR code to pair both phones on your local Wi-Fi.",
                            color = Color(0xFFB4C4D8), style = MaterialTheme.typography.bodySmall)
                        Button(enabled = !busy, onClick = {
                            scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                                .setPrompt("Scan the sender's KayX Share QR").setBeepEnabled(false))
                        }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.QrCodeScanner, null); Spacer(Modifier.width(8.dp))
                            Text(if (busy) "Receiving files…" else "Scan QR & Receive")
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Transfer status", style = MaterialTheme.typography.titleMedium)
                        Text(status.ifBlank { "Waiting for a sender. Received files are saved in Download/KayX." },
                            color = Color(0xFFB4C4D8), style = MaterialTheme.typography.bodySmall)
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
            }
        }

        GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Wifi, null, tint = Color(0xFF70D9FF), modifier = Modifier.size(26.dp))
                Column {
                    Text("Same Wi-Fi or hotspot", fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    Text("Both phones must be on the same local network. Internet is not required; KayX does not create a hotspot automatically.",
                        color = Color(0xFF9EB7D2), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        if (status.isNotBlank() && mode == "send") Text(status, color = Color(0xFF9EB7D2), style = MaterialTheme.typography.labelSmall)
    }
}
