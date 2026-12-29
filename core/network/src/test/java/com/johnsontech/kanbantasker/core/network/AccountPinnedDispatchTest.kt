package com.johnsontech.kanbantasker.core.network

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AccountPinnedDispatchTest {
    private val accountA = AuthenticatedSessionSnapshot(7, 1, "a-token")
    private val accountB = AuthenticatedSessionSnapshot(8, 2, "b-token")

    @Volatile private var current = accountA
    private val coordinator = mockk<AuthTokenCoordinator> { every { sessionSnapshot() } answers { current } }
    private val delegate = mockk<Call.Factory>()
    private val callFactory = AccountPinnedCallFactory(delegate, coordinator)
    private val request = Request.Builder().url("https://api.example.test/api/v1/workspaces/99/tasks").build()

    @Test fun `queued shared workspace mutation cannot acquire replacement account bearer`() {
        val pinned = capture(request)
        current = accountB
        val chain = mockk<Interceptor.Chain> { every { request() } returns pinned }

        assertThrows(IOException::class.java) { BearerTokenInterceptor(coordinator).intercept(chain) }
        verify(exactly = 0) { chain.proceed(any()) }
    }

    @Test fun `real OkHttp call captured before account switch never reaches transport`() {
        val dispatched = AtomicInteger()
        val client =
            OkHttpClient
                .Builder()
                .addInterceptor(BearerTokenInterceptor(coordinator))
                .addInterceptor { chain ->
                    dispatched.incrementAndGet()
                    response(chain.request())
                }.build()
        val queued = AccountPinnedCallFactory(client, coordinator).newCall(request)
        current = accountB
        assertThrows(IOException::class.java) { queued.execute() }
        assertEquals(0, dispatched.get())
    }

    @Test fun `same account replacement generation does not revive queued request`() {
        val pinned = capture(request)
        current = AuthenticatedSessionSnapshot(7, 3, "new-session")
        val chain = mockk<Interceptor.Chain> { every { request() } returns pinned }
        assertThrows(IOException::class.java) { BearerTokenInterceptor(coordinator).intercept(chain) }
        verify(exactly = 0) { chain.proceed(any()) }
    }

    @Test fun `dispatcher queued request never sends after account replacement`() {
        val dispatcher = Dispatcher().apply { maxRequests = 1 }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val dispatched = AtomicInteger()
        val client =
            OkHttpClient
                .Builder()
                .dispatcher(dispatcher)
                .addInterceptor(BearerTokenInterceptor(coordinator))
                .addInterceptor { chain ->
                    dispatched.incrementAndGet()
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    response(chain.request()).newBuilder().body("".toResponseBody()).build()
                }.build()
        val factory = AccountPinnedCallFactory(client, coordinator)
        val first = CompletableFuture<IOException?>()
        val queued = CompletableFuture<IOException?>()
        try {
            factory.newCall(request).enqueue(resultCallback(first))
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            factory.newCall(request).enqueue(resultCallback(queued))
            assertEquals(1, dispatcher.queuedCallsCount())
            current = accountB
            release.countDown()
            assertNull(first.get(5, TimeUnit.SECONDS))
            assertTrue(queued.get(5, TimeUnit.SECONDS) is StaleAuthenticatedRequestException)
            assertEquals(1, dispatched.get())
        } finally {
            release.countDown()
            dispatcher.cancelAll()
            dispatcher.executorService.shutdownNow()
            client.connectionPool.evictAll()
        }
    }

    private fun resultCallback(result: CompletableFuture<IOException?>) =
        object : Callback {
            override fun onFailure(
                call: Call,
                e: IOException,
            ) {
                result.complete(e)
            }

            override fun onResponse(
                call: Call,
                response: Response,
            ) {
                response.close()
                result.complete(null)
            }
        }

    @Test fun `coroutine owner survives suspension before call creation`() =
        runTest {
            val ready = CompletableDeferred<Unit>()
            val result =
                async {
                    runCatching {
                        AuthenticatedRequestOwnership.withOwner(AuthenticatedRequestOwner(7, 1) {}) {
                            ready.await()
                            callFactory.newCall(request)
                        }
                    }
                }
            runCurrent()
            current = accountB
            ready.complete(Unit)
            assertTrue(result.await().exceptionOrNull() is IOException)
            verify(exactly = 0) { delegate.newCall(any()) }
        }

    @Test fun `unchanged owner dispatches captured token not ambient refreshed token`() {
        val pinned = capture(request)
        current = AuthenticatedSessionSnapshot(7, 1, "rotated-token")
        val chain =
            mockk<Interceptor.Chain> {
                every { request() } returns pinned
                every { proceed(any()) } answers {
                    assertEquals("Bearer a-token", firstArg<Request>().header("Authorization"))
                    response(firstArg())
                }
            }
        BearerTokenInterceptor(coordinator).intercept(chain)
    }

    @Test fun `replacement during unauthorized refresh never creates a new account retry`() {
        val pinned = capture(request)
        coEvery { coordinator.refreshOwnedSession(accountA) } coAnswers {
            current = accountB
            true
        }
        assertNull(SessionAuthenticator(coordinator).authenticate(null, response(pinned)))
        coVerify(exactly = 1) { coordinator.refreshOwnedSession(accountA) }
    }

    @Test fun `already replaced unauthorized request does not refresh new account`() {
        val pinned = capture(request)
        current = accountB
        assertNull(SessionAuthenticator(coordinator).authenticate(null, response(pinned)))
        coVerify(exactly = 0) { coordinator.refreshOwnedSession(any()) }
    }

    @Test fun `explicit deletion token cannot attribute its denial to ambient account`() {
        current = accountB
        val deletion =
            request
                .newBuilder()
                .url("https://api.example.test/api/v1/account/deletion/operations")
                .header("Authorization", "Bearer a-token")
                .build()
        val pinned = capture(deletion)
        assertNull(pinned.tag(PinnedRequestAuthentication::class.java))
        val denied =
            response(pinned)
                .newBuilder()
                .code(403)
                .body("""{"code":"environment_access_denied"}""".toResponseBody())
                .build()
        val chain =
            mockk<Interceptor.Chain> {
                every { request() } returns pinned
                every { proceed(pinned) } returns denied
            }
        EnvironmentAccessInterceptor(coordinator).intercept(chain).close()
        coVerify(exactly = 0) { coordinator.onEnvironmentAccessDenied(any()) }
    }

    private fun capture(request: Request): Request {
        var captured: Request? = null
        every { delegate.newCall(any()) } answers {
            captured = firstArg()
            mockk<Call>()
        }
        callFactory.newCall(request)
        return requireNotNull(captured)
    }

    private fun response(request: Request) =
        Response
            .Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(401)
            .message("Unauthorized")
            .build()
}
