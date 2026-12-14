package com.kayx.manager.data.network

import android.net.Uri
import android.webkit.MimeTypeMap
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Tiny static-file HTTP server bound to loopback only. It supports website-root paths,
 * fetch(), ES modules and byte ranges for local HTML previews.
 */
class LocalWebServer(root: File) {
    private val rootDir: File = root.canonicalFile
    private var server: ServerSocket? = null
    private val pool = ThreadPoolExecutor(
        2, 4, 30L, TimeUnit.SECONDS, ArrayBlockingQueue(16)
    )

    /** Starts listening on a free loopback port and returns it. */
    @Synchronized
    fun start(): Int {
        check(server == null) { "Local preview server is already started" }
        val listener = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
        server = listener
        thread(isDaemon = true, name = "kayx-web") {
            while (!listener.isClosed) {
                val client = try { listener.accept() } catch (_: Exception) { break }
                try {
                    pool.execute { runCatching { handle(client) }.onFailure { runCatching { client.close() } } }
                } catch (_: RejectedExecutionException) {
                    runCatching { client.close() }
                }
            }
        }
        return listener.localPort
    }

    @Synchronized
    fun stop() {
        runCatching { server?.close() }
        server = null
        pool.shutdownNow()
    }

    private fun readLimitedLine(reader: BufferedReader, limit: Int): String? {
        val line = StringBuilder(minOf(limit, 256))
        while (true) {
            val value = reader.read()
            if (value < 0) return if (line.isEmpty()) null else line.toString()
            if (value == '\n'.code) return line.toString()
            if (value == '\r'.code) continue
            if (line.length >= limit) throw IOException("HTTP request header line is too long")
            line.append(value.toChar())
        }
    }

    private fun mimeOf(file: File): String {
        val ext = file.extension.lowercase()
        return when (ext) {
            "html", "htm", "xhtml" -> "text/html; charset=utf-8"
            "js", "mjs" -> "application/javascript; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "json", "map" -> "application/json; charset=utf-8"
            "svg" -> "image/svg+xml"
            "wasm" -> "application/wasm"
            "txt", "md", "log" -> "text/plain; charset=utf-8"
            "m3u8" -> "application/vnd.apple.mpegurl"
            "ts" -> "video/mp2t"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    private fun handle(socket: Socket) = socket.use { client ->
        client.soTimeout = 15_000
        val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val output = client.getOutputStream()
        var headOnly = false
        fun reply(code: Int, reason: String, body: String = reason) {
            val bytes = body.toByteArray(Charsets.UTF_8)
            val header = ("HTTP/1.1 $code $reason\\r\\nContent-Type: text/plain; charset=utf-8\\r\\n" +
                "Content-Length: ${bytes.size}\\r\\nConnection: close\\r\\n\\r\\n").toByteArray(Charsets.US_ASCII)
            output.write(header)
            if (!headOnly) output.write(bytes)
            output.flush()
        }

        val requestLine = readLimitedLine(reader, 8 * 1024) ?: return@use
        val parts = requestLine.split(' ', limit = 3)
        if (parts.size != 3 || parts[2] !in setOf("HTTP/1.0", "HTTP/1.1")) return@use reply(400, "Bad Request")
        val method = parts[0]
        headOnly = method == "HEAD"
        val target = parts[1]
        if (method != "GET" && method != "HEAD") return@use reply(405, "Method Not Allowed")

        var range: String? = null
        var host: String? = null
        var origin: String? = null
        var headerBytes = 0
        var headerCount = 0
        while (true) {
            val line = readLimitedLine(reader, 4 * 1024) ?: return@use reply(400, "Incomplete Headers")
            headerBytes += line.length + 2
            headerCount++
            if (headerBytes > 16 * 1024 || headerCount > 64) return@use reply(431, "Request Header Fields Too Large")
            if (line.isEmpty()) break
            val separator = line.indexOf(':')
            if (separator <= 0) return@use reply(400, "Malformed Header")
            val name = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()
            when {
                name.equals("range", true) -> range = value
                name.equals("host", true) -> host = value
                name.equals("origin", true) -> origin = value
            }
        }

        val port = server?.localPort ?: return@use reply(503, "Server Stopped")
        val expectedHost = "127.0.0.1:$port"
        val expectedOrigin = "http://$expectedHost"
        if (host != expectedHost) return@use reply(403, "Forbidden")
        if (origin != null && origin != expectedOrigin) return@use reply(403, "Forbidden")

        val decodedPath = Uri.decode(target.substringBefore('?').substringBefore('#')).trimStart('/')
        var file = File(rootDir, decodedPath).canonicalFile
        if (file.path != rootDir.path && !file.path.startsWith(rootDir.path + File.separator)) {
            return@use reply(403, "Forbidden")
        }
        if (file.isDirectory) file = File(file, "index.html")
        if (!file.isFile) return@use reply(404, "Not Found")

        val length = file.length()
        var start = 0L
        var end = length - 1
        var partial = false
        range?.takeIf { it.startsWith("bytes=") }?.removePrefix("bytes=")?.substringBefore(',')?.let { value ->
            val first = value.substringBefore('-').trim()
            val last = value.substringAfter('-', "").trim()
            if (first.isEmpty()) {
                last.toLongOrNull()?.let { start = (length - it).coerceAtLeast(0); partial = true }
            } else {
                first.toLongOrNull()?.let {
                    start = it
                    end = last.toLongOrNull()?.coerceAtMost(length - 1) ?: (length - 1)
                    partial = true
                }
            }
        }
        if (partial && (start > end || start >= length)) {
            output.write("HTTP/1.1 416 Range Not Satisfiable\r\nContent-Range: bytes */$length\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            output.flush()
            return@use
        }

        val count = if (length == 0L) 0L else end - start + 1
        val headers = StringBuilder(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            .append("Content-Type: ").append(mimeOf(file)).append("\r\n")
            .append("Content-Length: ").append(count).append("\r\n")
            .append("Accept-Ranges: bytes\r\n")
            .append("Cache-Control: no-cache\r\n")
            .append("X-Content-Type-Options: nosniff\r\n")
        if (partial) headers.append("Content-Range: bytes $start-$end/$length\r\n")
        headers.append("Connection: close\r\n\r\n")
        output.write(headers.toString().toByteArray(Charsets.US_ASCII))
        if (method == "GET" && count > 0) RandomAccessFile(file, "r").use { input ->
            input.seek(start)
            val buffer = ByteArray(64 * 1024)
            var remaining = count
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read <= 0) break
                output.write(buffer, 0, read)
                remaining -= read
            }
        }
        output.flush()
    }
}
