package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.sun.net.httpserver.HttpServer
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RetrofitRequestOwnershipTest {
    @Test fun `production Retrofit factory retains coroutine owner after suspension`() =
        runTest {
            val observed = AtomicInteger()
            val bearer = AtomicReference<String?>()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/api/v1/workspaces") { exchange ->
                observed.incrementAndGet()
                bearer.set(exchange.requestHeaders.getFirst("Authorization"))
                val body = """{"items":[],"nextCursor":null,"collectionVersion":"1"}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            try {
                var current = AuthenticatedSessionSnapshot(7, 1, "a-fixture")
                val coordinator = mockk<AuthTokenCoordinator> { every { sessionSnapshot() } answers { current } }
                val environment =
                    EnvironmentConfig(
                        name = "test",
                        apiBaseUrl = "http://127.0.0.1:${server.address.port}/",
                        webBaseUrl = "https://web.example.test/",
                        applicationId = "test.ownership",
                        versionName = "1",
                        playBillingEnabled = false,
                    )
                val api = KanbanApiFactory(environment, coordinator).create()
                val owner = AuthenticatedRequestOwner(7, 1) {}
                AuthenticatedRequestOwnership.withOwner(owner) { api.workspaces() }
                assertEquals(1, observed.get())
                assertEquals("Bearer a-fixture", bearer.get())

                val release = CompletableDeferred<Unit>()
                val pending =
                    async {
                        runCatching {
                            AuthenticatedRequestOwnership.withOwner(owner) {
                                release.await()
                                api.workspaces()
                            }
                        }
                    }
                runCurrent()
                current = AuthenticatedSessionSnapshot(8, 2, "b-fixture")
                release.complete(Unit)
                assertTrue(pending.await().exceptionOrNull() is StaleAuthenticatedRequestException)
                assertEquals(1, observed.get())
            } finally {
                server.stop(0)
            }
        }
}
