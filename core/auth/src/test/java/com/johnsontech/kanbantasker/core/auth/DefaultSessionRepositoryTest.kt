package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AuthRefreshRequest
import com.johnsontech.kanbantasker.core.network.KanbanSessionApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.SessionRefreshException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.Clock
import java.time.Instant

class DefaultSessionRepositoryTest {
    @Test fun `revoked session returns to sign in when disk cleanup fails during restore`() =
        runTest {
            coEvery { store.read() } returns StoredSession("revoked")
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } throws unauthorizedRefresh()
            coEvery { store.clear(any()) } throws IOException("disk unavailable")
            repository.restore()
            assertEquals(SessionState.SignedOut, repository.state.value)
            assertEquals(null, repository.currentAccessToken())
            assertEquals(null, repository.sessionSnapshot())
            assertTrue(repository.refresh() is Outcome.Failure)
            coVerify(exactly = 1) { api.refreshSession(any<AuthRefreshRequest>()) }
            coVerify(exactly = 1) { store.clear(any()) }
        }

    @Test fun `rejected exchange returns the authentication error and allows retry when cleanup fails`() =
        runTest {
            coEvery { store.read() } throws IOException("disk unavailable")
            repository.restore()
            val replacement = session("new", "new-refresh")
            coEvery { api.exchangeMicrosoft(any(), any()) } throws unauthorizedRefresh() andThen replacement
            coEvery { store.clear(any()) } throws IOException("disk unavailable")
            val result = repository.exchangeMicrosoftToken("rejected", "device")
            assertTrue(result is Outcome.Failure && result.error is AppError.Authentication)
            assertEquals(SessionState.SignedOut, repository.state.value)
            assertEquals(null, repository.sessionSnapshot())
            coVerify(exactly = 1) { store.clear(any()) }
            assertEquals(Outcome.Success(replacement.user), repository.exchangeMicrosoftToken("valid", "device"))
            assertEquals("new", repository.currentAccessToken())
        }

    @Test fun `unreadable session returns to sign in without attempting a second disk operation`() =
        runTest {
            coEvery { store.read() } throws IOException("unavailable")
            repository.restore()
            assertEquals(SessionState.SignedOut, repository.state.value)
            assertEquals(null, repository.sessionSnapshot())
            coVerify(exactly = 0) { store.clear(any()) }
            coVerify(exactly = 0) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test fun `failed session save stays signed out and a later sign in succeeds`() =
        runTest {
            coEvery { store.read() } returns null
            repository.restore()
            val generation = repository.generation
            val issued = session("access", "refresh")
            coEvery { api.exchangeMicrosoft(any(), any()) } returns issued
            coEvery { store.write("refresh") } throws IOException("write failed")

            val result = repository.exchangeMicrosoftToken("provider", "device")
            assertTrue(result is Outcome.Failure && result.error is AppError.Storage)
            assertEquals(SessionState.SignedOut, repository.state.value)
            assertEquals(generation, repository.generation)
            assertEquals(null, repository.sessionSnapshot())
            assertEquals(null, repository.currentAccessToken())

            coEvery { store.write("refresh") } returns Unit
            assertEquals(Outcome.Success(issued.user), repository.exchangeMicrosoftToken("provider", "device"))
            assertEquals(issued.user.id, repository.sessionSnapshot()?.accountId)
        }

    @Test fun `cancelled exchange save propagates cancellation`() =
        runTest {
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("access", "refresh")
            coEvery { store.write("refresh") } throws kotlinx.coroutines.CancellationException("Stopped")
            val result = runCatching { repository.exchangeMicrosoftToken("provider", "device") }
            assertTrue(result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
            assertEquals(null, repository.sessionSnapshot())
        }

    @Test fun `owned refresh preserves temporary failures instead of reporting unauthorized`() =
        runTest {
            val failures =
                listOf(
                    IOException("DNS unavailable"),
                    HttpException(Response.error<Any>(503, "{}".toResponseBody())),
                    HttpException(Response.error<Any>(429, "{}".toResponseBody())),
                )
            for (failure in failures) {
                repository.replaceSession(session("old", "refresh-old"))
                val owner = requireNotNull(repository.sessionSnapshot())
                coEvery { api.refreshSession(any<AuthRefreshRequest>()) } throws failure
                val caught = runCatching { repository.refreshOwnedSession(owner) }.exceptionOrNull()
                assertTrue(caught is SessionRefreshException)
                assertEquals(NetworkErrorMapper().map(failure), NetworkErrorMapper().map(requireNotNull(caught)))
                assertEquals(owner, repository.sessionSnapshot())
            }
        }

    @Test fun `replacement during cooldown storage read prevents old refresh token dispatch`() =
        runTest {
            repository.replaceSession(session("old", "refresh-old"))
            val owner = requireNotNull(repository.sessionSnapshot())
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            coEvery { store.refreshCooldown("refresh-old") } coAnswers {
                entered.complete(Unit)
                release.await()
                0L
            }
            val pending = async { repository.refreshOwnedSession(owner) }
            entered.await()
            repository.replaceSession(session("new", "refresh-new").copy(user = AuthUser(8, "Other", "other@test")))
            release.complete(Unit)
            assertFalse(pending.await())
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 0) { api.refreshSession(any<AuthRefreshRequest>()) }
            coVerify(exactly = 0) { store.clear(any()) }
        }

    @Test fun `queued generation scoped refresh cannot clear expired replacement session`() =
        runTest {
            repository.replaceSession(session("old", "refresh-old"))
            val generation = repository.generation
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } coAnswers {
                entered.complete(Unit)
                release.await()
                session("late", "refresh-late")
            }
            val active = async { repository.refreshAfterUnauthorized("old") }
            entered.await()
            val queued = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { repository.refresh(generation) }
            val replacement =
                session("new", "refresh-new").copy(
                    accessTokenExpiresAt = InstantValue(Instant.EPOCH),
                    refreshTokenExpiresAt = InstantValue(Instant.EPOCH),
                )
            repository.replaceSession(replacement)
            release.complete(Unit)
            assertFalse(active.await())
            assertTrue(queued.await() is Outcome.Failure)
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 1) { api.refreshSession(any<AuthRefreshRequest>()) }
            coVerify(exactly = 0) { store.clear(any()) }
        }

    @Test fun `stale restoration generation cannot read or mutate current session`() =
        runTest {
            val generation = repository.generation
            repository.replaceSession(session("new", "refresh-new"))
            repository.restore(generation)
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 0) { store.read() }
            coVerify(exactly = 0) { store.clear(any()) }
            coVerify(exactly = 0) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test fun `cancelled cold storage read preserves persisted session`() =
        runTest {
            val generation = repository.generation
            coEvery { store.read() } throws kotlinx.coroutines.CancellationException("Worker stopped")
            val result = runCatching { repository.restore(generation) }
            assertTrue(result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
            assertEquals(generation, repository.generation)
            coVerify(exactly = 0) { store.clear(any()) }
            coVerify(exactly = 0) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test fun `cancelled rotation recovery read does not revoke current session`() =
        runTest {
            repository.replaceSession(session("old", "refresh-old"))
            val owner = requireNotNull(repository.sessionSnapshot())
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } throws unauthorizedRefresh()
            coEvery { store.read() } throws kotlinx.coroutines.CancellationException("Worker stopped")
            val result = runCatching { repository.refreshOwnedSession(owner) }
            assertTrue(result.exceptionOrNull() is kotlinx.coroutines.CancellationException)
            assertEquals(owner, repository.sessionSnapshot())
            coVerify(exactly = 0) { store.clear(any()) }
        }

    private val api = mockk<KanbanSessionApiService>()
    private var now = 1_000L
    private val clock = mockk<Clock> { every { millis() } answers { now } }
    private val store = mockk<EncryptedSessionStore>(relaxed = true)
    private val cooldowns = mutableMapOf<String, Long>()

    init {
        coEvery { store.refreshCooldown(any()) } answers { cooldowns[firstArg()] ?: 0L }
        coEvery { store.recordRefreshCooldown(any(), any()) } answers { cooldowns[firstArg()] = secondArg() }
    }

    private val diagnostics = mockk<AuthDiagnostics>(relaxed = true)
    private val deviceName =
        mockk<DeviceNameProvider> {
            every { name } returns "Test device"
        }
    private val repository =
        DefaultSessionRepository(
            api = api,
            persistence = SessionPersistence(store, clock),
            errorMapper = NetworkErrorMapper(),
            deviceNameProvider = deviceName,
            diagnostics = diagnostics,
            selectionReset = {},
        )

    @Test fun `cold restore rate limit prevents a second request until its deadline`() =
        runTest {
            coEvery { store.read() } returns StoredSession("refresh-old")
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } throws HttpException(Response.error<Any>(429, "{}".toResponseBody()))
            repository.restore()
            assertTrue(repository.state.value is SessionState.Locked)
            now += 59_999
            assertEquals(Outcome.Failure(AppError.RateLimited(1)), repository.refresh())
            coVerify(exactly = 1) { api.refreshSession(any<AuthRefreshRequest>()) }
            now++
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } returns session("fresh", "refresh-new")
            assertTrue(repository.refresh() is Outcome.Success)
            assertTrue(repository.state.value is SessionState.Authenticated)
            coVerify(exactly = 2) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test fun `replacement account does not inherit session refresh cooldown`() =
        runTest {
            coEvery { store.read() } returns StoredSession("refresh-old")
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } throws HttpException(Response.error<Any>(429, "{}".toResponseBody()))
            repository.restore()
            val replacement = session("other", "refresh-other").copy(user = AuthUser(8, "Other", "other@test"))
            repository.replaceSession(replacement)
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } returns replacement.copy(accessToken = "fresh")
            assertTrue(repository.refreshOwnedSession(requireNotNull(repository.sessionSnapshot())))
            coVerify(exactly = 2) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test fun `recreated repository honors restoration cooldown before any refresh request`() =
        runTest {
            coEvery { store.read() } returns StoredSession("refresh-old")
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } throws HttpException(Response.error<Any>(429, "{}".toResponseBody()))
            repository.restore()
            now += 20_000
            val recreated = repository(api, store)
            recreated.restore()
            assertTrue(recreated.state.value is SessionState.Locked)
            assertEquals(Outcome.Failure(AppError.RateLimited(40_000)), recreated.refresh())
            coVerify(exactly = 1) { api.refreshSession(any<AuthRefreshRequest>()) }
            now += 40_000
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } returns session("fresh", "refresh-new")
            assertTrue(recreated.refresh() is Outcome.Success)
            coVerify(exactly = 2) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test
    fun `old owned unauthorized response cannot refresh replacement account`() =
        runTest {
            repository.replaceSession(session("old", "refresh-old"))
            val owner = requireNotNull(repository.sessionSnapshot())
            repository.replaceSession(session("new", "refresh-new").copy(user = AuthUser(8, "Other", "other@test")))
            assertFalse(repository.refreshOwnedSession(owner))
            repository.onEnvironmentAccessDenied(owner)
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 0) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test
    fun `late owned refresh failure cannot clear a new session`() =
        runTest {
            repository.replaceSession(session("old", "refresh-old"))
            val owner = requireNotNull(repository.sessionSnapshot())
            val release = CompletableDeferred<Unit>()
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } coAnswers {
                release.await()
                throw HttpException(Response.error<Any>(401, "{}".toResponseBody()))
            }
            val refresh = async { repository.refreshOwnedSession(owner) }
            yield()
            repository.replaceSession(session("replacement", "refresh-replacement"))
            release.complete(Unit)
            assertFalse(refresh.await())
            assertEquals("replacement", repository.currentAccessToken())
            repository.onEnvironmentAccessDenied(owner)
            assertEquals("replacement", repository.currentAccessToken())
        }

    @Test
    fun `concurrent unauthorized responses share one token rotation`() =
        runTest {
            val initial = session("stale-access", "refresh-1")
            val refreshed = session("fresh-access", "refresh-2")
            val releaseRefresh = CompletableDeferred<Unit>()
            coEvery { api.exchangeMicrosoft(any(), any()) } returns initial
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } coAnswers {
                releaseRefresh.await()
                refreshed
            }
            repository.exchangeMicrosoftToken("provider-token", "Test device")

            val first = async { repository.refreshAfterUnauthorized("stale-access") }
            val second = async { repository.refreshAfterUnauthorized("stale-access") }
            yield()
            releaseRefresh.complete(Unit)

            assertTrue(first.await())
            assertTrue(second.await())
            assertEquals("fresh-access", repository.currentAccessToken())
            coVerify(exactly = 1) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test fun `late refresh cannot replace a newly signed in account`() =
        runTest {
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("old", "refresh-old")
            repository.exchangeMicrosoftToken("provider", "device")
            val release = CompletableDeferred<Unit>()
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } coAnswers {
                release.await()
                session("late", "refresh-late")
            }
            val pending = async { repository.refreshAfterUnauthorized("old") }
            yield()
            coEvery { api.exchangeMicrosoft(any(), any()) } returns
                session("new", "refresh-new").copy(user = AuthUser(8, "Other", "other@test"))
            repository.exchangeMicrosoftToken("other-provider", "device")
            release.complete(Unit)
            assertFalse(pending.await())
            assertEquals("new", repository.currentAccessToken())
            assertFalse(repository.clearIfOwned(7))
            assertEquals("new", repository.currentAccessToken())
        }

    @Test fun `late exchange cannot resurrect a confirmed deleted session`() =
        runTest {
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("old", "refresh-old")
            repository.exchangeMicrosoftToken("provider", "device")
            val release = CompletableDeferred<Unit>()
            coEvery { api.exchangeMicrosoft(any(), any()) } coAnswers {
                release.await()
                session("late", "refresh-late")
            }
            val pending = async { repository.exchangeMicrosoftToken("provider", "device") }
            yield()
            assertTrue(repository.clearIfOwned(7))
            release.complete(Unit)
            assertTrue(pending.await() is Outcome.Failure)
            assertEquals(null, repository.currentAccessToken())
        }

    @Test
    fun `same-account token rotation preserves the session authority generation`() =
        runTest {
            val initial = session("stale-access", "refresh-1")
            val refreshed = session("fresh-access", "refresh-2")
            coEvery { api.exchangeMicrosoft(any(), any()) } returns initial
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } returns refreshed
            repository.exchangeMicrosoftToken("provider-token", "Test device")
            val loginGeneration = repository.generation

            assertTrue(repository.refreshAfterUnauthorized("stale-access"))

            assertEquals(loginGeneration, repository.generation)
            assertEquals("fresh-access", repository.currentAccessToken())
        }

    @Test
    fun `concurrent unauthorized responses share one transient refresh failure`() =
        runTest {
            val initial = session("stale-access", "refresh-1")
            val releaseRefresh = CompletableDeferred<Unit>()
            coEvery { api.exchangeMicrosoft(any(), any()) } returns initial
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } coAnswers {
                releaseRefresh.await()
                throw IOException("Backend unavailable")
            }
            repository.exchangeMicrosoftToken("provider-token", "Test device")

            val first = async { repository.refreshAfterUnauthorized("stale-access") }
            val second = async { repository.refreshAfterUnauthorized("stale-access") }
            yield()
            releaseRefresh.complete(Unit)

            assertFalse(first.await())
            assertFalse(second.await())
            coVerify(exactly = 1) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test
    fun `superseded persisted refresh token recovers a stale runtime without signing out`() =
        runTest {
            val sharedApi = mockk<KanbanSessionApiService>()
            val sharedStore = mockk<EncryptedSessionStore>()
            coEvery { sharedStore.refreshCooldown(any()) } returns 0L
            var storedRefreshToken = ""
            coEvery { sharedStore.write(any()) } answers {
                storedRefreshToken = firstArg()
            }
            coEvery { sharedStore.read() } answers { StoredSession(storedRefreshToken) }
            coEvery { sharedStore.clear(any()) } returns Unit
            val firstRepository = repository(sharedApi, sharedStore)
            val staleRepository = repository(sharedApi, sharedStore)
            val initial = session("stale-access", "refresh-1")
            val rotated = session("rotated-access", "refresh-2")
            val recovered = session("recovered-access", "refresh-3")
            var staleRefreshCalls = 0
            coEvery { sharedApi.exchangeMicrosoft(any(), any()) } returns initial
            coEvery { sharedApi.refreshSession(match { it.refreshToken == "refresh-1" }) } answers {
                staleRefreshCalls += 1
                if (staleRefreshCalls == 1) rotated else throw unauthorizedRefresh()
            }
            coEvery { sharedApi.refreshSession(match { it.refreshToken == "refresh-2" }) } returns recovered
            firstRepository.exchangeMicrosoftToken("provider-token", "Test device")
            staleRepository.exchangeMicrosoftToken("provider-token", "Test device")

            assertTrue(firstRepository.refreshAfterUnauthorized("stale-access"))
            assertTrue(staleRepository.refreshAfterUnauthorized("stale-access"))

            assertEquals("recovered-access", staleRepository.currentAccessToken())
            assertTrue(staleRepository.state.value is com.johnsontech.kanbantasker.core.model.SessionState.Authenticated)
            coVerify(exactly = 0) { sharedStore.clear(any()) }
            coVerify(exactly = 1) { sharedApi.refreshSession(match { it.refreshToken == "refresh-2" }) }
            verify(exactly = 0) { diagnostics.sessionFailure("refresh", any(), any()) }
        }

    @Test
    fun `browser code exchange logs safe stage and returns customer-safe network error`() =
        runTest {
            coEvery { store.read() } returns null
            coEvery { api.exchangeSessionCode(any()) } throws
                SocketTimeoutException("failed to connect to /127.0.0.1:5002 after 20000ms")

            val outcome = repository.exchangeBrowserCode("one-time-code", "Test device")

            assertTrue(outcome is Outcome.Failure)
            assertEquals(
                "Kanban Cloud could not be reached. Check your connection and try again.",
                (outcome as Outcome.Failure).error.message,
            )
            verify(exactly = 1) {
                diagnostics.sessionFailure(
                    stage = "browser_code_exchange",
                    error = any<SocketTimeoutException>(),
                    mappedError = any(),
                )
            }
        }

    @Test fun `late unauthorized refresh cannot clear a newly signed in account`() =
        runTest {
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("old", "refresh-old")
            repository.exchangeMicrosoftToken("provider", "device")
            val release = CompletableDeferred<Unit>()
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } coAnswers {
                release.await()
                throw unauthorizedRefresh()
            }
            val pending = async { repository.refreshAfterUnauthorized("old") }
            yield()
            coEvery { api.exchangeMicrosoft(any(), any()) } returns
                session("new", "refresh-new").copy(user = AuthUser(8, "Other", "other@test"))
            repository.exchangeMicrosoftToken("other-provider", "device")
            release.complete(Unit)
            assertFalse(pending.await())
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 0) { store.clear(any()) }
        }

    @Test fun `late disk restoration cannot replace an explicit new sign in`() =
        runTest {
            val release = CompletableDeferred<Unit>()
            coEvery { store.read() } coAnswers {
                release.await()
                StoredSession("old-refresh")
            }
            val restoring = async { repository.restore() }
            yield()
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("new", "new-refresh")
            repository.exchangeMicrosoftToken("provider", "device")
            release.complete(Unit)
            restoring.await()
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 0) { api.refreshSession(any<AuthRefreshRequest>()) }
        }

    @Test fun `failed secure cleanup preserves owner so confirmed cleanup can retry`() =
        runTest {
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("old", "refresh-old")
            repository.exchangeMicrosoftToken("provider", "device")
            coEvery { store.clear(any()) } throws IOException("secure storage unavailable")
            assertTrue(runCatching { repository.clearIfOwned(7) }.isFailure)
            assertEquals("old", repository.currentAccessToken())
            coEvery { store.clear(any()) } returns Unit
            assertTrue(repository.clearIfOwned(7))
            assertEquals(null, repository.currentAccessToken())
        }

    @Test fun `same account sign in fences older refresh and environment denial`() =
        runTest {
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("old", "refresh-old")
            repository.exchangeMicrosoftToken("provider", "device")
            val owner = requireNotNull(repository.sessionSnapshot())
            val previousState = repository.state.value
            val release = CompletableDeferred<Unit>()
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } coAnswers {
                release.await()
                session("late-refresh", "refresh-late")
            }
            val pending = async { repository.refreshOwnedSession(owner) }
            yield()
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("new", "refresh-new")
            repository.exchangeMicrosoftToken("new-provider", "device")
            assertTrue(repository.generation > owner.generation)
            assertTrue(repository.state.value != previousState)
            release.complete(Unit)

            assertFalse(pending.await())
            repository.onEnvironmentAccessDenied(owner)
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 0) { store.write("refresh-late") }
            coVerify(exactly = 0) { store.clear(any()) }
        }

    @Test fun `superseded token recovery honors and records the current token cooldown`() =
        runTest {
            repository.replaceSession(session("old-access", "old-refresh"))
            val owner = requireNotNull(repository.sessionSnapshot())
            coEvery { store.read() } returns StoredSession("rotated-refresh")
            cooldowns["rotated-refresh"] = 61_000
            coEvery { api.refreshSession(match<AuthRefreshRequest> { it.refreshToken == "old-refresh" }) } throws unauthorizedRefresh()
            val waiting = runCatching { repository.refreshOwnedSession(owner) }.exceptionOrNull()
            assertEquals(AppError.RateLimited(60_000), NetworkErrorMapper().map(requireNotNull(waiting)))
            coVerify(exactly = 1) { api.refreshSession(any<AuthRefreshRequest>()) }
            assertEquals(61_000L, cooldowns["rotated-refresh"])
            now = 61_000
            coEvery { api.refreshSession(match<AuthRefreshRequest> { it.refreshToken == "rotated-refresh" }) } throws
                HttpException(Response.error<Any>(429, "{}".toResponseBody()))
            val limited = runCatching { repository.refreshOwnedSession(owner) }.exceptionOrNull()
            assertEquals(AppError.RateLimited(60_000), NetworkErrorMapper().map(requireNotNull(limited)))
            assertEquals(121_000L, cooldowns["rotated-refresh"])
        }

    @Test fun `cold restoration preserves its fence but explicit sign in replaces it`() =
        runTest {
            coEvery { store.read() } returns StoredSession("refresh-old")
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } returns session("restored", "refresh-new")
            val startingGeneration = repository.generation
            repository.restore()
            assertEquals(startingGeneration, repository.generation)
            assertTrue(repository.state.value is SessionState.Authenticated)
            repository.replaceSession(session("replacement", "refresh-replacement"))
            assertTrue(repository.generation > startingGeneration)
        }

    @Test fun `clock rollback rebases persisted session cooldown once within the server cap`() =
        runTest {
            coEvery { store.read() } returns StoredSession("refresh-old")
            cooldowns["refresh-old"] = 3_661_000
            repository.restore()
            assertEquals(301_000L, cooldowns["refresh-old"])
            assertEquals(Outcome.Failure(AppError.RateLimited(300_000)), repository.refresh())
            coVerify(exactly = 0) { api.refreshSession(any<AuthRefreshRequest>()) }
            now += 300_000
            coEvery { api.refreshSession(any<AuthRefreshRequest>()) } returns session("fresh", "refresh-new")
            assertTrue(repository.refresh() is Outcome.Success)
        }

    private fun session(
        accessToken: String,
        refreshToken: String,
    ) = AuthSession(
        accessToken = accessToken,
        accessTokenExpiresAt = InstantValue(Instant.now().plusSeconds(3_600)),
        refreshToken = refreshToken,
        refreshTokenExpiresAt = InstantValue(Instant.now().plusSeconds(86_400)),
        user = AuthUser(id = 7, displayName = "Android User", email = "android@example.test"),
    )

    private fun repository(
        api: KanbanSessionApiService,
        store: EncryptedSessionStore,
    ) = DefaultSessionRepository(
        api = api,
        persistence = SessionPersistence(store, clock),
        errorMapper = NetworkErrorMapper(),
        deviceNameProvider = deviceName,
        diagnostics = diagnostics,
        selectionReset = {},
    )

    private fun unauthorizedRefresh(): HttpException =
        HttpException(
            Response.error<Unit>(
                401,
                """{"message":"Your session has expired."}"""
                    .toResponseBody("application/problem+json".toMediaType()),
            ),
        )
}
