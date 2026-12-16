package io.github.hgwdwi.tsubakireader.next.source

import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OkHttpMangaHtmlTransportTest {
    @Test
    fun cancellingBlockedHtmlRequestClosesSocketAndFreesHostSlotForRetry() = runBlocking {
        val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 8_000
        val worker = Executors.newSingleThreadExecutor()
        val firstRequest = CountDownLatch(1)
        val firstClosed = CountDownLatch(1)
        val client = OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
        client.dispatcher.maxRequestsPerHost = 1
        val transport = OkHttpMangaHtmlTransport(client)
        val base = "http://127.0.0.1:${server.localPort}"
        try {
            val fixture = worker.submit(Runnable {
                server.accept().use { first ->
                    first.soTimeout = 8_000
                    val reader = first.getInputStream().bufferedReader(Charsets.US_ASCII)
                    assertTrue(requireNotNull(reader.readLine()).startsWith("GET /blocked "))
                    while (requireNotNull(reader.readLine()).isNotEmpty()) {
                        // Consume headers; never send a response to this request.
                    }
                    firstRequest.countDown()
                    // Closing/cancelling the Call must close the underlying exchange
                    // even though the server has not produced headers or a body.
                    try {
                        assertEquals(-1, reader.read())
                    } catch (_: SocketException) {
                        // A reset is also an observed closed exchange.
                    }
                    firstClosed.countDown()
                }
                server.accept().use { second ->
                    second.soTimeout = 8_000
                    readHeaders(second, "/retry")
                    val body = "retry-ok".encodeToByteArray()
                    second.getOutputStream().apply {
                        write(("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\n" +
                            "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").encodeToByteArray())
                        write(body)
                        flush()
                    }
                }
            })
            val blocked = launch(Dispatchers.Default) { transport.get("$base/blocked", emptyMap()) }
            assertTrue("first request never reached fixture", firstRequest.await(5, TimeUnit.SECONDS))
            withTimeout(3_000) { blocked.cancelAndJoin() }
            assertTrue(blocked.isCancelled)
            assertTrue("cancellation did not release the held exchange", firstClosed.await(5, TimeUnit.SECONDS))
            assertEquals("retry-ok", withTimeout(5_000) { transport.get("$base/retry", emptyMap()) })
            fixture.get(5, TimeUnit.SECONDS)
            Unit
        } finally {
            client.dispatcher.cancelAll()
            server.close()
            worker.shutdownNow()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
        }
    }

    private fun readHeaders(socket: Socket, path: String) {
        val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
        assertTrue(requireNotNull(reader.readLine()).startsWith("GET $path "))
        while (requireNotNull(reader.readLine()).isNotEmpty()) {
            // Consume request headers.
        }
    }
}
