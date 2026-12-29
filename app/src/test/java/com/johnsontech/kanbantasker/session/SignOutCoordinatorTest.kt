package com.johnsontech.kanbantasker.session

import com.johnsontech.kanbantasker.core.auth.GoogleSignInClient
import com.johnsontech.kanbantasker.core.auth.MicrosoftSignInClient
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.notifications.PushRegistrationCoordinator
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class SignOutCoordinatorTest {
    private val sessions = mockk<SessionRepository>(relaxed = true)
    private val push = mockk<PushRegistrationCoordinator>(relaxed = true)
    private val microsoft = mockk<MicrosoftSignInClient>(relaxed = true)
    private val google = mockk<GoogleSignInClient>(relaxed = true)
    private val coordinator = SignOutCoordinator(sessions, push, microsoft, google)

    @Test fun `a rejected sign out leaves the new account and all provider state untouched`() =
        runTest {
            every { sessions.beginSignOut(1L) } returns false
            coordinator.signOut(1L)
            coVerify(exactly = 0) { push.unregisterBeforeLogout(any()) }
            coVerify(exactly = 0) { microsoft.signOut() }
            coVerify(exactly = 0) { google.clearCredentialState() }
            coVerify(exactly = 0) { sessions.logout(any()) }
        }

    @Test fun `the outgoing generation is retired throughout authenticated cleanup`() =
        runTest {
            val started = CompletableDeferred<Boolean>()
            val release = CompletableDeferred<Unit>()
            var retiring = false
            every { sessions.generation } returns 1L
            every { sessions.beginSignOut(1L) } answers {
                retiring = true
                true
            }
            coEvery { push.unregisterBeforeLogout(1L) } coAnswers {
                started.complete(retiring)
                release.await()
            }
            val logout = launch { coordinator.signOut(1L) }
            assertTrue(started.await())
            coVerify(exactly = 0) { sessions.logout(any()) }
            release.complete(Unit)
            logout.join()
            coVerify(exactly = 1) { sessions.logout(1L) }
        }
}
