package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.sun.net.httpserver.HttpServer
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CapabilityObservationTest {
    @Test fun `twenty concurrent owned calls share one positive observation`() =
        runTest {
            val fixture = CapabilityFixture()
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.delegate.pagingCapabilities() } coAnswers {
                fixture.reads++
                release.await()
                fixture.value
            }
            val pending = List(20) { async { fixture.read() } }
            runCurrent()
            assertEquals(1, fixture.reads)
            release.complete(Unit)
            pending.forEach { assertEquals(fixture.value, it.await()) }
            assertEquals(1, fixture.reads)
        }

    @Test fun `expiry is fixed at sixty seconds and hits never renew it`() =
        runTest {
            val fixture = CapabilityFixture()
            fixture.read()
            fixture.now = TimeUnit.SECONDS.toNanos(59)
            fixture.read()
            assertEquals(1, fixture.reads)
            fixture.now = TimeUnit.SECONDS.toNanos(60)
            fixture.read()
            assertEquals(2, fixture.reads)
        }

    @Test fun `store and every returned collections list are independent copies`() =
        runTest {
            val fixture = CapabilityFixture()
            val original = mutableListOf("lists", "list-items")
            fixture.value = fixture.value.copy(collections = original)
            val first = fixture.read()
            original.clear()
            (first.collections as MutableList).clear()
            val second = fixture.read()
            assertEquals(listOf("lists", "list-items"), second.collections)
            (second.collections as MutableList).clear()
            assertEquals(listOf("lists", "list-items"), fixture.read().collections)
            assertEquals(1, fixture.reads)
        }

    @Test fun `unsupported version bounds and blank collections are never cached`() =
        runTest {
            val fixture = CapabilityFixture()
            val invalid =
                listOf(
                    fixture.value.copy(version = 2),
                    fixture.value.copy(defaultPageSize = 49),
                    fixture.value.copy(maxPageSize = 101),
                    fixture.value.copy(collections = listOf(" ")),
                )
            invalid.forEach { value ->
                fixture.value = value
                repeat(2) { assertEquals(value, fixture.read()) }
            }
            assertEquals(8, fixture.reads)
        }

    @Test fun `HTTP failures including missing endpoint propagate and are not cached`() =
        runTest {
            val fixture = CapabilityFixture()
            for (status in listOf(401, 403, 404, 405, 429, 503)) {
                coEvery { fixture.delegate.pagingCapabilities() } coAnswers {
                    fixture.reads++
                    throw HttpException(Response.error<Unit>(status, "".toResponseBody()))
                }
                repeat(2) { assertEquals(status, (runCatching { fixture.read() }.exceptionOrNull() as HttpException).code()) }
            }
            assertEquals(12, fixture.reads)
        }

    @Test fun `unowned requests bypass observation and base instances are isolated`() =
        runTest {
            val fixture = CapabilityFixture()
            repeat(2) { fixture.api.pagingCapabilities() }
            fixture.read()
            fixture.read()
            val other = CapabilityObservingKanbanApiService(fixture.delegate, "https://other.example.test/", fixture.coordinator)
            AuthenticatedRequestOwnership.withOwner(fixture.owner()) { other.pagingCapabilities() }
            assertEquals(4, fixture.reads)
        }

    @Test fun `malformed response failure is not retained as an observation`() =
        runTest {
            val fixture = CapabilityFixture()
            coEvery { fixture.delegate.pagingCapabilities() } throws kotlinx.serialization.SerializationException()
            repeat(2) {
                assertTrue(runCatching { fixture.read() }.exceptionOrNull() is kotlinx.serialization.SerializationException)
            }
            fixture.restoreResponse()
            fixture.read()
            fixture.read()
            assertEquals(1, fixture.reads)
        }
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class CapabilityObservationOwnershipTest {
    @Test fun `owner replacement evicts the only entry rather than retaining an account map`() =
        runTest {
            val fixture = CapabilityFixture()
            fixture.read()
            fixture.current = AuthenticatedSessionSnapshot(8, 2, "replacement-fixture")
            fixture.read()
            fixture.current = AuthenticatedSessionSnapshot(7, 3, "new-original-fixture")
            fixture.read()
            assertEquals(3, fixture.reads)
        }

    @Test fun `held old generation cannot publish into replacement owner`() =
        runTest {
            val fixture = CapabilityFixture()
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.delegate.pagingCapabilities() } coAnswers {
                fixture.reads++
                release.await()
                fixture.value
            }
            val pending = async { runCatching { fixture.read() } }
            runCurrent()
            fixture.current = AuthenticatedSessionSnapshot(7, 2, "replacement-fixture")
            release.complete(Unit)
            assertTrue(pending.await().exceptionOrNull() is StaleAuthenticatedRequestException)
            fixture.read()
            assertEquals(2, fixture.reads)
        }

    @Test fun `cached observation still validates session and access authority`() =
        runTest {
            val fixture = CapabilityFixture()
            val owner = fixture.owner()
            fixture.read(owner)
            fixture.current = AuthenticatedSessionSnapshot(8, 2, "replacement-fixture")
            assertTrue(runCatching { fixture.read(owner) }.exceptionOrNull() is StaleAuthenticatedRequestException)
            fixture.read()
            val denied = AuthenticatedRequestOwner(8, 2) { error("access changed") }
            assertTrue(runCatching { fixture.read(denied) }.exceptionOrNull() is StaleAuthenticatedRequestException)
            assertEquals(2, fixture.reads)
        }

    @Test fun `cancelled waiter does not cancel the active owned read or add another fetch`() =
        runTest {
            val fixture = CapabilityFixture()
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.delegate.pagingCapabilities() } coAnswers {
                fixture.reads++
                release.await()
                fixture.value
            }
            val active = async { fixture.read() }
            runCurrent()
            val waiter = async { fixture.read() }
            runCurrent()
            waiter.cancel()
            release.complete(Unit)
            active.await()
            fixture.read()
            assertTrue(waiter.isCancelled)
            assertEquals(1, fixture.reads)
        }

    @Test fun `cancelled fetch releases gate and never publishes an observation`() =
        runTest {
            val fixture = CapabilityFixture()
            coEvery { fixture.delegate.pagingCapabilities() } throws CancellationException()
            assertTrue(runCatching { fixture.read() }.exceptionOrNull() is CancellationException)
            fixture.restoreResponse()
            fixture.read()
            fixture.read()
            assertEquals(1, fixture.reads)
        }

    @Test fun `expired observation is not returned on transport failure`() =
        runTest {
            val fixture = CapabilityFixture()
            fixture.read()
            fixture.now = TimeUnit.MINUTES.toNanos(1)
            coEvery { fixture.delegate.pagingCapabilities() } throws java.io.IOException()
            assertTrue(runCatching { fixture.read() }.exceptionOrNull() is java.io.IOException)
            fixture.restoreResponse()
            fixture.read()
            assertEquals(2, fixture.reads)
        }
}

class CapabilityObservationFactoryTest {
    @Test fun `actual factory sends twenty one owned data pages but only one capability request`() =
        runTest {
            val capabilities = AtomicInteger()
            val pages = AtomicInteger()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/api/v1/paging/capabilities") { exchange ->
                capabilities.incrementAndGet()
                val body = """{"version":1,"defaultPageSize":50,"maxPageSize":100,"collections":["lists"]}""".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.createContext("/api/v1/workspaces/99/lists") { exchange ->
                if (exchange.requestHeaders.getFirst("Authorization") == "Bearer transport-fixture") pages.incrementAndGet()
                val body = """{"items":[],"nextCursor":null,"collectionVersion":"1","totalCount":0}""".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            server.start()
            try {
                var current = AuthenticatedSessionSnapshot(7, 1, "transport-fixture")
                val coordinator = mockk<AuthTokenCoordinator> { every { sessionSnapshot() } answers { current } }
                val environment =
                    EnvironmentConfig(
                        "test",
                        "http://127.0.0.1:${server.address.port}/",
                        "https://web.example.test/",
                        "test.observation",
                        "1",
                        false,
                    )
                val api = KanbanApiFactory(environment, coordinator).create()
                val owner = AuthenticatedRequestOwner(7, 1) {}
                AuthenticatedRequestOwnership.withOwner(owner) {
                    repeat(21) {
                        api.pagingCapabilities()
                        api.listCatalogPage(99, "", null)
                    }
                }
                current = AuthenticatedSessionSnapshot(7, 2, "replacement-fixture")
                assertTrue(
                    runCatching {
                        AuthenticatedRequestOwnership.withOwner(owner) { api.listCatalogPage(99, "", null) }
                    }.exceptionOrNull() is StaleAuthenticatedRequestException,
                )
                assertEquals(1, capabilities.get())
                assertEquals(21, pages.get())
            } finally {
                server.stop(0)
            }
        }
}

private class CapabilityFixture {
    var current = AuthenticatedSessionSnapshot(7, 1, "fixture")
    val coordinator = mockk<AuthTokenCoordinator> { every { sessionSnapshot() } answers { current } }
    val delegate = mockk<KanbanApiService>()
    var value = PagingCapabilitiesWire(1, 50, 100, listOf("lists", "list-items"))
    var reads = 0
    var now = 0L
    val api = CapabilityObservingKanbanApiService(delegate, "https://api.example.test/", coordinator) { now }

    init {
        restoreResponse()
    }

    fun owner() = AuthenticatedRequestOwner(current.accountId, current.generation) {}

    suspend fun read(authority: AuthenticatedRequestOwner = owner()): PagingCapabilitiesWire =
        AuthenticatedRequestOwnership.withOwner(authority) { api.pagingCapabilities() }

    fun restoreResponse() {
        coEvery { delegate.pagingCapabilities() } coAnswers {
            reads++
            this@CapabilityFixture.value
        }
    }
}
