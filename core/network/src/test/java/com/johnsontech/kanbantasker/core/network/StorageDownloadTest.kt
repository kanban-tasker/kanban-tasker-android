package com.johnsontech.kanbantasker.core.network

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class StorageDownloadTest {
    @Test
    fun `response bytes are copied off the calling UI thread`() =
        runBlocking {
            val caller = Thread.currentThread()
            val bytes = ByteArray(32 * 1024) { 42 }
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val destination = Files.createTempFile("storage-thread-", ".bin").toFile()
            server.createContext("/file") { exchange ->
                exchange.sendResponseHeaders(200, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            server.start()
            var callbackThread: Thread? = null
            try {
                DirectStorageClient().download(
                    "http://127.0.0.1:${server.address.port}/file",
                    destination,
                    bytes.size.toLong(),
                ) { _, _ -> callbackThread = Thread.currentThread() }
                assertEquals(bytes.size.toLong(), destination.length())
                assertNotEquals("Body copy must not run on its caller", caller, callbackThread)
            } finally {
                server.stop(0)
                destination.delete()
            }
        }

    @Test
    fun `cancellation closes a stalled response without waiting for the rest of its body`() =
        runBlocking {
            val started = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            val destination = Files.createTempFile("storage-cancel-", ".bin").toFile()
            server.createContext("/file") { exchange ->
                runCatching {
                    exchange.sendResponseHeaders(200, 16384)
                    exchange.responseBody.use {
                        it.write(ByteArray(8192))
                        it.flush()
                        check(release.await(10, TimeUnit.SECONDS))
                        it.write(ByteArray(8192))
                    }
                }
            }
            server.start()
            Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { ui ->
                val download =
                    launch(ui) {
                        DirectStorageClient().download("http://127.0.0.1:${server.address.port}/file", destination, 16384) { sent, _ ->
                            if (sent > 0) started.complete(Unit)
                        }
                    }
                try {
                    withTimeout(5000) { started.await() }
                    withTimeout(2000) { download.cancelAndJoin() }
                    // The server is still withholding bytes. Cancellation must not wait for it.
                    assertEquals(1L, release.count)
                    withTimeout(5000) { while (destination.exists()) delay(10) }
                    assertTrue(download.isCancelled)
                } finally {
                    release.countDown()
                    download.cancelAndJoin()
                    server.stop(0)
                    destination.delete()
                }
            }
        }

    @Test
    fun `expired link preserves the retry discriminator without retaining a file`() {
        assertDownloadFailure(403, "expired", 7, StorageLinkExpiredException::class.java)
    }

    @Test
    fun `oversized and truncated responses cannot publish authorized files`() {
        assertDownloadFailure(200, "too large", 3, IOException::class.java)
        assertDownloadFailure(200, "short", 12, IOException::class.java)
    }

    private fun assertDownloadFailure(
        status: Int,
        body: String,
        expected: Long,
        type: Class<out Throwable>,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val destination = Files.createTempFile("storage-rejected-", ".bin").toFile()
        server.createContext("/file") { exchange ->
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            assertThrows(type) {
                runBlocking {
                    DirectStorageClient().download(
                        "http://127.0.0.1:${server.address.port}/file",
                        destination,
                        expected,
                    ) { _, _ -> }
                }
            }
            assertFalse(destination.exists())
        } finally {
            server.stop(0)
            destination.delete()
        }
    }
}
