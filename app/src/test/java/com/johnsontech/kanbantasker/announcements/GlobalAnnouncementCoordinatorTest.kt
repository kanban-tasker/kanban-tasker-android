package com.johnsontech.kanbantasker.announcements

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AppAnnouncement
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class GlobalAnnouncementCoordinatorTest {
    private val sessionState = MutableStateFlow<SessionState>(SessionState.SignedOut)
    private val accessState = MutableStateFlow<AccessState>(AccessState.Loading)
    private var generation = 1L
    private val session =
        object : SessionRepository {
            override val state = sessionState
            override val generation: Long get() = this@GlobalAnnouncementCoordinatorTest.generation

            override suspend fun restore(expectedGeneration: Long) = error("Not used")

            override suspend fun exchangeMicrosoftToken(
                providerAccessToken: String,
                deviceName: String,
            ): Outcome<AuthUser> = error("Not used")

            override suspend fun googleLoginChallenge() = error("Not used")

            override suspend fun exchangeGoogleCredential(
                challengeHandle: String,
                idToken: String,
                deviceName: String,
            ): Outcome<AuthUser> = error("Not used")

            override suspend fun exchangeBrowserCode(
                code: String,
                deviceName: String,
            ): Outcome<AuthUser> = error("Not used")

            override suspend fun refresh(expectedGeneration: Long): Outcome<AuthUser> = error("Not used")

            override suspend fun replaceSession(session: AuthSession): Outcome<AuthUser> = error("Not used")

            override suspend fun logout(expectedGeneration: Long) = error("Not used")

            override fun currentAccessToken(): String? = null
        }
    private val access =
        object : AccessRepository {
            override val state = accessState

            override suspend fun refreshForSession(
                accountId: Int,
                sessionGeneration: Long,
            ): Outcome<BillingOverview> = error("Not used by this fixture")

            override suspend fun refresh(): Outcome<BillingOverview> = error("Not used")

            override fun lock(reason: String) = error("Not used")

            override fun clear() = error("Not used")
        }
    private val account = mockk<AccountRepository>()

    @Test
    fun `loads only with authenticated access and clears immediately on sign out`() =
        runTest {
            coEvery { account.announcements() } returns
                Outcome.Success(listOf(announcement(1, "info"), announcement(2, "critical")))
            val coordinator = GlobalAnnouncementCoordinator(session, access, account, announcementScope())
            runCurrent()
            coVerify(exactly = 0) { account.announcements() }

            sessionState.value = SessionState.Authenticated(AuthUser(7, "User", "user@example.test"))
            accessState.value = AccessState.Granted(BillingOverview())
            runCurrent()

            assertEquals(
                2L,
                coordinator.state.value.current
                    ?.id,
            )
            coVerify(exactly = 1) { account.announcements() }

            sessionState.value = SessionState.SignedOut
            runCurrent()
            assertNull(coordinator.state.value.current)
        }

    @Test
    fun `background discovery failure stays quiet and a later refresh recovers`() =
        runTest {
            coEvery { account.announcements() } returns Outcome.Failure(AppError.Network("Offline"))
            val coordinator = GlobalAnnouncementCoordinator(session, access, account, announcementScope())
            sessionState.value = SessionState.Authenticated(AuthUser(7, "User", "user@example.test"))
            accessState.value = AccessState.Granted(BillingOverview())
            runCurrent()
            assertNull(coordinator.state.value.current)
            assertNull(coordinator.state.value.error)
            assertEquals(false, coordinator.state.value.refreshing)

            val critical = announcement(4, "critical")
            coEvery { account.announcements() } returns Outcome.Success(listOf(critical))
            coordinator.refresh()
            runCurrent()
            assertEquals(critical, coordinator.state.value.current)
            coEvery { account.announcements() } returns Outcome.Failure(AppError.Network("Offline"))
            coordinator.refresh()
            runCurrent()
            assertEquals(critical, coordinator.state.value.current)
            assertNull(coordinator.state.value.error)
        }

    @Test
    fun `failed optimistic dismissal restores the announcement with feedback`() =
        runTest {
            val critical = announcement(4, "critical")
            val dismissal = kotlinx.coroutines.CompletableDeferred<Outcome<Unit>>()
            coEvery { account.announcements() } returns Outcome.Success(listOf(critical))
            coEvery { account.dismissAnnouncement(4) } coAnswers { dismissal.await() }
            val coordinator = GlobalAnnouncementCoordinator(session, access, account, announcementScope())
            sessionState.value = SessionState.Authenticated(AuthUser(7, "User", "user@example.test"))
            accessState.value = AccessState.Granted(BillingOverview())
            runCurrent()

            coordinator.dismiss(4)
            assertNull(coordinator.state.value.current)
            dismissal.complete(Outcome.Failure(AppError.Network("Offline")))
            runCurrent()

            assertEquals(
                4L,
                coordinator.state.value.current
                    ?.id,
            )
            assertNotNull(coordinator.state.value.error)
        }

    @Test
    fun `dismissal cannot be undone by a stale refresh response`() =
        runTest {
            val item = announcement(5, "warning")
            var loadCount = 0
            coEvery { account.announcements() } coAnswers {
                loadCount += 1
                if (loadCount == 1) {
                    Outcome.Success(listOf(item))
                } else {
                    try {
                        awaitCancellation()
                    } catch (_: kotlinx.coroutines.CancellationException) {
                        Outcome.Success(listOf(item))
                    }
                }
            }
            coEvery { account.dismissAnnouncement(5) } returns Outcome.Success(Unit)
            val coordinator = GlobalAnnouncementCoordinator(session, access, account, announcementScope())
            sessionState.value = SessionState.Authenticated(AuthUser(7, "User", "user@example.test"))
            accessState.value = AccessState.Granted(BillingOverview())
            runCurrent()

            coordinator.refresh()
            runCurrent()
            coordinator.dismiss(5)
            runCurrent()

            assertNull(coordinator.state.value.current)
            coVerify(exactly = 1) { account.dismissAnnouncement(5) }
        }

    @Test
    fun `account change clears old content before the new account response`() =
        runTest {
            val secondResponse = kotlinx.coroutines.CompletableDeferred<Outcome<List<AppAnnouncement>>>()
            var loadCount = 0
            coEvery { account.announcements() } coAnswers {
                loadCount += 1
                if (loadCount == 1) {
                    Outcome.Success(listOf(announcement(6, "info")))
                } else {
                    secondResponse.await()
                }
            }
            val coordinator = GlobalAnnouncementCoordinator(session, access, account, announcementScope())
            sessionState.value = SessionState.Authenticated(AuthUser(7, "First", "first@example.test"))
            accessState.value = AccessState.Granted(BillingOverview())
            runCurrent()
            assertEquals(
                6L,
                coordinator.state.value.current
                    ?.id,
            )

            generation += 1
            sessionState.value = SessionState.Authenticated(AuthUser(8, "Second", "second@example.test"))
            runCurrent()

            assertNull(coordinator.state.value.current)
            secondResponse.complete(Outcome.Success(listOf(announcement(7, "critical"))))
            runCurrent()
            assertEquals(
                7L,
                coordinator.state.value.current
                    ?.id,
            )
        }

    @Test
    fun `severity policy orders critical then warning then info`() {
        val ordered =
            listOf(announcement(1, "info"), announcement(2, "critical"), announcement(3, "warning"))
                .sortedWith(GlobalAnnouncementPolicy.order)

        assertEquals(listOf(2L, 3L, 1L), ordered.map(AppAnnouncement::id))
    }

    @Test
    fun `action URL allowlist accepts only hosted web destinations`() {
        assertEquals("https://kanbantasker.app/update", GlobalAnnouncementPolicy.safeActionUrl("https://kanbantasker.app/update"))
        assertEquals("http://example.test/info", GlobalAnnouncementPolicy.safeActionUrl("http://example.test/info"))
        assertNull(GlobalAnnouncementPolicy.safeActionUrl("javascript:alert(1)"))
        assertNull(GlobalAnnouncementPolicy.safeActionUrl("https:///missing-host"))
        assertNull(GlobalAnnouncementPolicy.safeActionUrl("mailto:support@example.test"))
    }

    private fun announcement(
        id: Long,
        severity: String,
    ) = AppAnnouncement(
        id = id,
        title = "Announcement $id",
        body = "Details",
        severity = severity,
        placement = "global",
        audience = "all",
        startsAt = InstantValue(Instant.parse("2026-08-03T12:00:00Z")),
    )

    private fun TestScope.announcementScope(): CoroutineScope =
        CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
}
