package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AuthLogoutRequest
import com.johnsontech.kanbantasker.core.network.KanbanSessionApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.Instant

class SessionSignOutTest {
    private val api = mockk<KanbanSessionApiService>()
    private val store = mockk<EncryptedSessionStore>(relaxed = true)
    private val repository =
        DefaultSessionRepository(
            api,
            SessionPersistence(store, Clock.systemUTC()),
            NetworkErrorMapper(),
            mockk(relaxed = true),
            mockk(relaxed = true),
            {},
        )

    @Test fun `provider cleanup blocks unlink and new exchanges until local logout completes`() =
        runTest {
            repository.replaceSession(session("old", "old-refresh"))
            val generation = repository.generation
            assertFalse(repository.beginSignOut(generation - 1))
            assertNull(repository.retiringGeneration)
            assertTrue(repository.beginSignOut(generation))
            assertFalse(repository.beginSignOut(generation))
            assertEquals(generation, repository.retiringGeneration)
            assertTrue(repository.replaceSession(session("late", "late-refresh")) is Outcome.Failure)
            assertTrue(repository.exchangeMicrosoftToken("late-provider", "device") is Outcome.Failure)
            coVerify(exactly = 0) { store.write("late-refresh") }
            coVerify(exactly = 0) { api.exchangeMicrosoft(any(), any()) }
            assertEquals("old", repository.sessionSnapshot()?.accessToken)
            coEvery { api.logout(any()) } returns Response.success(Unit)
            repository.logout(generation)
            assertEquals(SessionState.SignedOut, repository.state.value)
            assertNull(repository.retiringGeneration)
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("new", "new-refresh")
            assertTrue(repository.exchangeMicrosoftToken("sign-in", "device") is Outcome.Success)
            assertFalse(repository.beginSignOut(generation))
            assertNull(repository.retiringGeneration)
        }

    @Test fun `sign out beginning during unlink storage write revokes the rotated token without publishing it`() =
        runTest {
            repository.replaceSession(session("old", "old-refresh"))
            val generation = repository.generation
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            coEvery { store.write("rotated-refresh") } coAnswers {
                started.complete(Unit)
                release.await()
            }
            val unlink = async { repository.replaceSession(session("rotated", "rotated-refresh")) }
            started.await()
            assertTrue(repository.beginSignOut(generation))
            release.complete(Unit)
            assertTrue(unlink.await() is Outcome.Failure)
            assertEquals(generation, repository.generation)
            assertEquals("old", repository.sessionSnapshot()?.accessToken)
            coEvery { api.logout(any()) } returns Response.success(Unit)
            repository.logout(generation)
            coVerify(exactly = 1) { api.logout(AuthLogoutRequest("rotated-refresh")) }
            assertEquals(SessionState.SignedOut, repository.state.value)
        }

    @Test fun `old sign out cannot clear a new login by the same user`() =
        runTest {
            repository.replaceSession(session("old", "old-refresh"))
            val previous = repository.generation
            repository.replaceSession(session("new", "new-refresh"))
            repository.logout(previous)
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 0) { store.clear(any()) }
            coVerify(exactly = 0) { api.logout(any()) }
        }

    @Test fun `manual logout revokes the outgoing session even when storage fails and failed revoke cannot restore it`() =
        runTest {
            repository.replaceSession(session("old", "old-refresh"))
            val owner = requireNotNull(repository.sessionSnapshot())
            coEvery { store.clear(any()) } throws IOException("disk unavailable")
            coEvery { api.logout(any()) } throws IOException("offline")
            repository.logout()
            assertTrue(repository.generation > owner.generation)
            assertEquals(SessionState.SignedOut, repository.state.value)
            assertEquals(null, repository.currentAccessToken())
            assertEquals(null, repository.sessionSnapshot())
            coVerify(exactly = 1) { store.invalidateSessionKey() }
            coVerify(exactly = 1) { api.logout(AuthLogoutRequest("old-refresh")) }
            assertTrue(repository.replaceSession(session("late", "late-refresh")) is Outcome.Failure)
            assertFalse(repository.refreshOwnedSession(owner))
            coVerify(exactly = 0) { store.write("late-refresh") }
            coVerify(exactly = 0) { api.refreshSession(any()) }
            val replacement = session("new", "new-refresh").copy(user = AuthUser(8, "Other", "other@test"))
            coEvery { api.exchangeMicrosoft(any(), any()) } returns replacement
            assertEquals(Outcome.Success(replacement.user), repository.exchangeMicrosoftToken("new-provider", "device"))
            assertEquals(8, repository.sessionSnapshot()?.accountId)
        }

    @Test fun `failed key invalidation locks access until manual logout succeeds and never refreshes`() =
        runTest {
            repository.replaceSession(session("old", "old-refresh"))
            coEvery { store.clear(any()) } throws IOException("disk unavailable")
            coEvery { store.invalidateSessionKey() } throws java.security.KeyStoreException("unavailable")
            coEvery { api.logout(any()) } returns Response.success(Unit)
            repository.logout()
            assertTrue((repository.state.value as SessionState.Locked).signOutPending)
            assertEquals(null, repository.currentAccessToken())
            assertEquals(null, repository.sessionSnapshot())
            assertTrue(repository.refresh() is Outcome.Failure)
            assertTrue(repository.exchangeBrowserCode("old-code", "device") is Outcome.Failure)
            assertTrue(repository.exchangeMicrosoftToken("stale", "device") is Outcome.Failure)
            assertTrue(repository.replaceSession(session("late", "late-refresh")) is Outcome.Failure)
            repository.restore()
            coVerify(exactly = 0) { api.refreshSession(any()) }
            coVerify(exactly = 0) { api.exchangeMicrosoft(any(), any()) }
            coVerify(exactly = 0) { api.exchangeSessionCode(any()) }
            coEvery { store.clear(any()) } returns Unit
            repository.logout()
            assertEquals(SessionState.SignedOut, repository.state.value)
            coVerify(exactly = 1) { api.logout(AuthLogoutRequest("old-refresh")) }
        }

    @Test fun `late revocation cannot clear a replacement login`() =
        runTest {
            repository.replaceSession(session("old", "old-refresh"))
            val revoke = CompletableDeferred<Response<Unit>>()
            coEvery { api.logout(any()) } coAnswers { revoke.await() }
            val signingOut = async { repository.logout() }
            yield()
            assertEquals(SessionState.SignedOut, repository.state.value)
            coEvery { api.exchangeMicrosoft(any(), any()) } returns session("new", "new-refresh")
            assertTrue(repository.exchangeMicrosoftToken("new-provider", "device") is Outcome.Success)
            revoke.complete(Response.success(Unit))
            signingOut.await()
            assertEquals("new", repository.currentAccessToken())
            coVerify(exactly = 1) { store.clear(any()) }
            coVerify(exactly = 0) { store.invalidateSessionKey() }
            coVerify(exactly = 1) { api.logout(AuthLogoutRequest("old-refresh")) }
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
}
