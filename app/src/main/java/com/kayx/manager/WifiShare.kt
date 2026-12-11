package com.kayx.manager

import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.kayx.manager.ui.glass.GlassCard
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

private class KayXShareServer(private val files: List<File>) {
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

private suspend fun receiveKayXShare(link: String, progress: (String) -> Unit) = withContext(Dispatchers.IO) {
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
            var shown = -1L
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
                        if (percent != shown) {
                            shown = percent
                            progress("${i + 1}/${list.length()} · $name · $percent%")
                        }
                    }
                }
            }
            check(done == total) { "$name अधूरी receive हुई" }
            check(part.renameTo(target)) { "$name save नहीं हुई" }
        } finally {
            connection.disconnect()
            part.delete()
        }
    }
    progress("${list.length()} file(s) Download/KayX में save हुईं")
}

@Composable
fun WifiShareScreen(selected: List<File>, onBack: () -> Unit = {}) {
    val files = remember(selected) { selected.filter { it.isFile && it.canRead() }.distinctBy { it.absolutePath } }
    var retry by remember { mutableIntStateOf(0) }
    val server = remember(files, retry) { files.takeIf { it.isNotEmpty() }?.let(::KayXShareServer) }
    DisposableEffect(server) { onDispose { server?.stop() } }

    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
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
            } finally {
                busy = false
            }
        }
    }

    BackHandler(onBack = onBack)
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
            .verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Column(Modifier.weight(1f)) {
                Text("Wi-Fi Share", style = MaterialTheme.typography.headlineSmall)
                Text("Transfer files between phones", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (files.isNotEmpty()) {
            val shareUrl = server?.url
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(34.dp))
                    Text("Send files", style = MaterialTheme.typography.titleLarge)
                    Text("${files.size} selected file(s)", style = MaterialTheme.typography.bodyMedium)
                    when {
                        shareUrl == null -> {
                            Text("Wi-Fi या hotspot चालू करें और दोबारा कोशिश करें.",
                                color = MaterialTheme.colorScheme.error)
                            OutlinedButton(onClick = { retry++ }) {
                                Icon(Icons.Default.Refresh, null)
                                Spacer(Modifier.width(8.dp))
                                Text("Retry")
                            }
                        }
                        else -> {
                            val qrBitmap = remember(shareUrl) { makeShareQr(shareUrl).asImageBitmap() }
                            Image(qrBitmap, "Wi-Fi Share QR code", Modifier.size(236.dp))
                            SelectionContainer { Text(shareUrl, style = MaterialTheme.typography.bodySmall) }
                            Text("दूसरे phone पर KayX → Wi-Fi Share → Receive दबाकर QR scan करें.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("भेजते समय यह screen खुली रखें.", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        } else {
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.QrCodeScanner, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp))
                    Text("Receive files", style = MaterialTheme.typography.titleLarge)
                    Text("कोई file select करना जरूरी नहीं है। Sender के phone पर दिख रहा KayX QR scan करें.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Receive from another phone", style = MaterialTheme.typography.titleMedium)
                Button(
                    enabled = !busy,
                    onClick = {
                        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Sender का KayX QR scan करें").setBeepEnabled(false))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.QrCodeScanner, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (busy) "Receiving…" else "Receive · Scan QR")
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall)
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Network requirement", style = MaterialTheme.typography.titleSmall)
                Text("दोनों phones एक ही Wi-Fi network या एक ही phone के hotspot से जुड़े होने चाहिए. KayX खुद hotspot create या enable नहीं करता.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Received files: Download/KayX", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
