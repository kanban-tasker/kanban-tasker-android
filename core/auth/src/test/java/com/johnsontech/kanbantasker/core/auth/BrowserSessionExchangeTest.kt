package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.KanbanSessionApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.Instant

class BrowserSessionExchangeTest {
    private val api = mockk<KanbanSessionApiService>()
    private val store = mockk<EncryptedSessionStore>(relaxed = true)
    private var selectionResets = 0
    private val repository = newRepository()

    private fun newRepository() =
        DefaultSessionRepository(
            api = api,
            persistence = SessionPersistence(store, Clock.systemUTC()),
            errorMapper = NetworkErrorMapper(),
            deviceNameProvider = mockk { every { name } returns "Test device" },
            diagnostics = mockk(relaxed = true),
            selectionReset = { selectionResets++ },
        )

    private fun session(
        accessToken: String,
        refreshToken: String,
    ) = AuthSession(
        accessToken = accessToken,
        accessTokenExpiresAt = InstantValue(Instant.MAX),
        refreshToken = refreshToken,
        refreshTokenExpiresAt = InstantValue(Instant.MAX),
        user = AuthUser(7, "Android User", "android@example.test"),
    )

    @Test fun `recreated browser callback waits for an empty restore before exchanging its code`() =
        runTest {
            val read = CompletableDeferred<StoredSession?>()
            coEvery { store.read() } coAnswers { read.await() }
            val restored = async(start = CoroutineStart.UNDISPATCHED) { repository.restore() }
            val login = session("browser", "browser-refresh")
            coEvery { api.exchangeSessionCode(any()) } returns login
            val callback = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("code", "device") }
            coVerify(exactly = 0) { api.exchangeSessionCode(any()) }
            read.complete(null)
            restored.await()
            assertEquals(Outcome.Success(login.user), callback.await())
            assertEquals("browser", repository.currentAccessToken())
            // Both the confirmed empty restore and the accepted browser login retire prior selections.
            assertEquals(2, selectionResets)
            coVerify(exactly = 1) { store.read() }
            coVerify(exactly = 1) { api.exchangeSessionCode(any()) }
            coVerify(exactly = 1) { store.write("browser-refresh") }
        }

    @Test fun `browser callback arriving first restores the saved account and cannot replace it`() =
        runTest {
            coEvery { store.read() } returns StoredSession("saved")
            coEvery { api.refreshSession(any()) } returns session("restored", "renewed")
            assertTrue(repository.exchangeBrowserCode("code", "device") is Outcome.Failure)
            assertEquals("restored", repository.currentAccessToken())
            assertTrue(repository.exchangeBrowserCode("second", "device") is Outcome.Failure)
            coVerify(exactly = 1) { api.refreshSession(any()) }
            coVerify(exactly = 0) { api.exchangeSessionCode(any()) }
            coVerify(exactly = 0) { store.clear(any()) }
        }

    @Test fun `browser callback does not bypass a locked session or unreadable storage`() =
        runTest {
            coEvery { store.read() } returns StoredSession("saved")
            coEvery { api.refreshSession(any()) } throws IOException("offline")
            assertTrue(repository.exchangeBrowserCode("code", "device") is Outcome.Failure)
            assertTrue(repository.state.value is SessionState.Locked)
            val recreated = newRepository()
            coEvery { store.read() } throws IOException("unreadable")
            assertTrue(recreated.exchangeBrowserCode("code", "device") is Outcome.Failure)
            assertEquals(SessionState.SignedOut, recreated.state.value)
            coVerify(exactly = 0) { api.exchangeSessionCode(any()) }
            coVerify(exactly = 0) { store.write(any()) }
        }

    @Test fun `logout while the callback waits on storage supersedes the empty restore`() =
        runTest {
            val read = CompletableDeferred<StoredSession?>()
            coEvery { store.read() } coAnswers { read.await() }
            val callback = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("code", "device") }
            repository.logout()
            read.complete(null)
            assertTrue(callback.await() is Outcome.Failure)
            assertEquals(SessionState.SignedOut, repository.state.value)
            coVerify(exactly = 0) { api.exchangeSessionCode(any()) }
            coVerify(exactly = 0) { store.write(any()) }
        }

    @Test fun `cancelling a callback during restore leaves the next sign in available`() =
        runTest {
            val read = CompletableDeferred<StoredSession?>()
            coEvery { store.read() } coAnswers { read.await() }
            val callback = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("code", "device") }
            callback.cancelAndJoin()
            assertTrue(callback.isCancelled)
            coVerify(exactly = 0) { api.exchangeSessionCode(any()) }
            read.complete(null)
            val login = session("new", "refresh")
            coEvery { api.exchangeSessionCode(any()) } returns login
            assertEquals(Outcome.Success(login.user), repository.exchangeBrowserCode("new-code", "device"))
            coVerify(exactly = 1) { api.exchangeSessionCode(any()) }
        }

    @Test fun `simultaneous browser callbacks cannot exchange over the winning account`() =
        runTest {
            coEvery { store.read() } returns null
            val response = CompletableDeferred<AuthSession>()
            coEvery { api.exchangeSessionCode(any()) } coAnswers { response.await() }
            val first = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("first", "device") }
            val duplicate = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("other", "device") }
            response.complete(session("winner", "refresh"))
            assertTrue(first.await() is Outcome.Success)
            assertTrue(duplicate.await() is Outcome.Failure)
            assertEquals("winner", repository.currentAccessToken())
            coVerify(exactly = 1) { api.exchangeSessionCode(any()) }
            coVerify(exactly = 1) { store.write(any()) }
        }

    @Test fun `logout during browser exchange fences the response and a waiting callback`() =
        runTest {
            coEvery { store.read() } returns null
            val response = CompletableDeferred<AuthSession>()
            coEvery { api.exchangeSessionCode(any()) } coAnswers { response.await() }
            val pending = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("first", "device") }
            val queued = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("second", "device") }
            repository.logout()
            response.complete(session("late", "late-refresh"))
            assertTrue(pending.await() is Outcome.Failure)
            assertTrue(queued.await() is Outcome.Failure)
            assertEquals(SessionState.SignedOut, repository.state.value)
            coVerify(exactly = 1) { api.exchangeSessionCode(any()) }
            coVerify(exactly = 0) { store.write(any()) }
        }

    @Test fun `browser callback during logout cleanup cannot sign in after credentials are cleared`() =
        runTest {
            repository.replaceSession(session("saved", "saved-refresh"))
            val clear = CompletableDeferred<Unit>()
            coEvery { store.clear(any()) } coAnswers { clear.await() }
            val login = session("new", "new-refresh")
            coEvery { api.exchangeSessionCode(any()) } returns login
            val logout = async(start = CoroutineStart.UNDISPATCHED) { repository.logout() }
            coVerify(exactly = 1) { store.clear(any()) }
            val callback = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("late", "device") }
            clear.complete(Unit)
            logout.await()
            assertTrue(callback.await() is Outcome.Failure)
            assertEquals(SessionState.SignedOut, repository.state.value)
            coVerify(exactly = 0) { api.exchangeSessionCode(any()) }
            coVerify(exactly = 0) { store.write("new-refresh") }
            assertEquals(Outcome.Success(login.user), repository.exchangeBrowserCode("new-code", "device"))
            coVerify(exactly = 1) { api.exchangeSessionCode(any()) }
        }

    @Test fun `browser exchange cannot replace a different account that signed in while waiting`() =
        runTest {
            coEvery { store.read() } returns null
            val response = CompletableDeferred<AuthSession>()
            coEvery { api.exchangeSessionCode(any()) } coAnswers { response.await() }
            val pending = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("code", "device") }
            repository.replaceSession(session("other", "other-refresh").copy(user = AuthUser(8, "Other", "other@test")))
            response.complete(session("late", "late-refresh"))
            assertTrue(pending.await() is Outcome.Failure)
            assertEquals(8, repository.sessionSnapshot()?.accountId)
            coVerify(exactly = 0) { store.write("late-refresh") }
        }

    @Test fun `a rejected stored token cannot be mistaken for an empty restore`() =
        runTest {
            coEvery { store.read() } returns StoredSession("expired")
            coEvery { api.refreshSession(any()) } throws HttpException(Response.error<Any>(401, "{}".toResponseBody()))
            assertTrue(repository.exchangeBrowserCode("code", "device") is Outcome.Failure)
            assertEquals(SessionState.SignedOut, repository.state.value)
            coVerify(exactly = 0) { api.exchangeSessionCode(any()) }
            coVerify(exactly = 0) { store.write(any()) }
        }

    @Test fun `cancelled browser exchange cannot publish a late success`() =
        runTest {
            coEvery { store.read() } returns null
            val response = CompletableDeferred<AuthSession>()
            coEvery { api.exchangeSessionCode(any()) } coAnswers { withContext(NonCancellable) { response.await() } }
            val pending = async(start = CoroutineStart.UNDISPATCHED) { repository.exchangeBrowserCode("code", "device") }
            pending.cancel()
            response.complete(session("late", "late-refresh"))
            pending.join()
            assertTrue(pending.isCancelled)
            assertEquals(SessionState.SignedOut, repository.state.value)
            coVerify(exactly = 0) { store.write(any()) }
        }
}
