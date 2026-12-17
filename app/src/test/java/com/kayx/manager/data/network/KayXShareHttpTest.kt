package com.kayx.manager.data.network

import java.io.EOFException
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KayXShareHttpTest {
    private fun withResponse(response: String, block: (Int) -> Unit) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    while (reader.readLine()?.isNotEmpty() == true) Unit
                    socket.getOutputStream().apply {
                        write(response.toByteArray(Charsets.US_ASCII))
                        flush()
                    }
                }
            }
            try { block(server.localPort) } finally { worker.join(2_000) }
        }
    }

    @Test fun readsOnlyTheDeclaredResponseBody() {
        val payload = "KayX test payload"
        withResponse("HTTP/1.1 200 OK\r\nContent-Length: ${payload.toByteArray().size}\r\nX-KayX-SHA256: abc123\r\nConnection: close\r\n\r\n$payload") { port ->
            openKayXShareHttp("127.0.0.1", port, "/0123456789abcdef0123456789abcdef/list").use { response ->
                assertEquals(payload.toByteArray().size.toLong(), response.contentLength)
                assertEquals("abc123", response.header("x-kayx-sha256"))
                assertArrayEquals(payload.toByteArray(), response.body.readBytes())
            }
        }
    }

    @Test fun rejectsTruncatedResponseInsteadOfAcceptingPartialFile() {
        withResponse("HTTP/1.1 200 OK\r\nContent-Length: 12\r\nConnection: close\r\n\r\nshort") { port ->
            openKayXShareHttp("127.0.0.1", port, "/0123456789abcdef0123456789abcdef/0").use { response ->
                val failure = runCatching { response.body.readBytes() }.exceptionOrNull()
                assertTrue(failure is EOFException)
            }
        }
    }

    @Test fun rejectsRedirectResponses() {
        withResponse("HTTP/1.1 302 Found\r\nContent-Length: 0\r\nLocation: http://evil.invalid/\r\n\r\n") { port ->
            val failure = runCatching {
                openKayXShareHttp("127.0.0.1", port, "/0123456789abcdef0123456789abcdef/list")
            }.exceptionOrNull()
            assertTrue(failure is IllegalArgumentException)
        }
    }

    @Test fun rejectsNonPrivateRemoteHostsAndMalformedPaths() {
        assertTrue(runCatching {
            openKayXShareHttp("8.8.8.8", 80, "/0123456789abcdef0123456789abcdef/list")
        }.isFailure)
        assertTrue(runCatching {
            openKayXShareHttp("127.0.0.1", 80, "/../../etc/passwd")
        }.isFailure)
    }
}
