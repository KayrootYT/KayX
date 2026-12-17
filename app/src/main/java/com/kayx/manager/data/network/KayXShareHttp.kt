package com.kayx.manager.data.network

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.EOFException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket

/**
 * Minimal HTTP/1.1 client for the user-initiated KayX Share LAN protocol.
 *
 * It deliberately uses a raw socket instead of HttpURLConnection so the app-wide
 * cleartext policy can remain disabled. The caller validates a numeric private-LAN
 * address from a scanned KayX QR code before invoking this function.
 */
internal class KayXShareHttpResponse internal constructor(
    private val socket: Socket,
    private val source: BufferedInputStream,
    val contentLength: Long,
    private val headers: Map<String, String>
) : Closeable {
    fun header(name: String): String? = headers[name.lowercase()]

    val body: InputStream = object : InputStream() {
        private var remaining = contentLength

        override fun read(): Int {
            if (remaining == 0L) return -1
            val value = source.read()
            if (value < 0) throw EOFException("KayX Share connection ended before the declared file size")
            remaining--
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (length == 0) return 0
            if (remaining == 0L) return -1
            val count = source.read(buffer, offset, minOf(length.toLong(), remaining).toInt())
            if (count < 0) throw EOFException("KayX Share connection ended before the declared file size")
            remaining -= count
            return count
        }

        override fun close() = this@KayXShareHttpResponse.close()
    }

    override fun close() {
        runCatching { socket.close() }
    }
}

internal fun openKayXShareHttp(host: String, port: Int, path: String): KayXShareHttpResponse {
    require(host.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))) { "KayX Share requires a numeric IPv4 address" }
    require(port in 1..65535) { "Invalid KayX Share port" }
    require(path.matches(Regex("/[a-fA-F0-9]{32}/(?:list|[0-9]{1,6})"))) { "Invalid KayX Share request path" }
    val address = InetAddress.getByName(host)
    require(address.isSiteLocalAddress || address.isLoopbackAddress) { "KayX Share is limited to a private LAN address" }

    val socket = Socket()
    try {
        socket.connect(InetSocketAddress(address, port), 10_000)
        socket.soTimeout = 20_000
        val source = BufferedInputStream(socket.getInputStream())
        val request = "GET $path HTTP/1.1\r\nHost: $host:$port\r\nConnection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(request.toByteArray(Charsets.US_ASCII))
            flush()
        }

        fun readLine(maxBytes: Int): String {
            val bytes = ArrayList<Byte>(minOf(maxBytes, 256))
            var previous = -1
            while (bytes.size < maxBytes) {
                val next = source.read()
                if (next < 0) throw EOFException("KayX Share closed while sending HTTP headers")
                if (previous == 13 && next == 10) {
                    bytes.removeAt(bytes.lastIndex)
                    return bytes.toByteArray().toString(Charsets.ISO_8859_1)
                }
                bytes += next.toByte()
                previous = next
            }
            throw IllegalArgumentException("KayX Share HTTP headers are too large")
        }

        val status = readLine(4096).split(' ', limit = 3)
        require(status.size >= 2 && status[0].startsWith("HTTP/1.") && status[1] == "200") {
            "KayX Share request failed: HTTP ${status.getOrNull(1) ?: "invalid response"}"
        }
        val headers = linkedMapOf<String, String>()
        var headerBytes = 0
        while (true) {
            val line = readLine(8192)
            headerBytes += line.length
            require(headerBytes <= 16 * 1024) { "KayX Share headers are too large" }
            if (line.isEmpty()) break
            val separator = line.indexOf(':')
            require(separator > 0) { "Malformed KayX Share HTTP header" }
            val name = line.substring(0, separator).trim().lowercase()
            val value = line.substring(separator + 1).trim()
            require(name !in headers) { "Duplicate KayX Share HTTP header: $name" }
            headers[name] = value
        }
        require(headers["transfer-encoding"] == null) { "Unsupported KayX Share transfer encoding" }
        val length = headers["content-length"]?.toLongOrNull()
            ?: throw IllegalArgumentException("KayX Share response has no valid content length")
        require(length >= 0L) { "Invalid KayX Share content length" }
        return KayXShareHttpResponse(socket, source, length, headers)
    } catch (failure: Throwable) {
        runCatching { socket.close() }
        throw failure
    }
}
