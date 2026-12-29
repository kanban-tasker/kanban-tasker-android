package com.johnsontech.kanbantasker.core.notifications

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.time.Clock
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ReminderDeliveryCoordinatorTest {
    private var generation = 1L
    private val sessionState = MutableStateFlow<SessionState>(authenticated(101))
    private val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
    private var now = 1_000L
    private val session =
        mockk<SessionRepository> {
            every { state } returns sessionState
            every { retiringGeneration } returns null
            every { this@mockk.generation } answers { this@ReminderDeliveryCoordinatorTest.generation }
        }
    private val access =
        mockk<AccessRepository> {
            every { state } returns accessState
            every { generation } returns 1L
            coEvery { refreshForSession(101, any()) } returns Outcome.Success(BillingOverview())
        }
    private val api = mockk<KanbanApiService>()
    private val clock = mockk<Clock> { every { millis() } answers { now } }
    private val coordinator = ReminderDeliveryCoordinator(session, access, api, "development", clock)
    private val reminder = ReminderRequest(101, 22, 33, "reminder-1", 600_000, "development")
    private val task = KanbanTask(id = 33, boardId = 7, title = "Private task", category = "Open", workspaceId = 22)
    private val shown = mutableListOf<Int>()

    init {
        coEvery { api.task(22, 33) } returns task
    }

    @Test fun accessNetworkFailureRetriesWithoutShowingThenRevalidatesOnRecovery() =
        runTest {
            coEvery { access.refreshForSession(101, any()) } coAnswers {
                accessState.value = AccessState.Unavailable("Network")
                Outcome.Failure(AppError.Network("DNS unavailable"))
            }
            assertEquals(ReminderDeliveryOutcome.Retry, deliver())
            assertTrue(shown.isEmpty())
            coVerify(exactly = 0) { api.task(any(), any()) }
            coEvery { access.refreshForSession(101, any()) } coAnswers {
                accessState.value = AccessState.Granted(BillingOverview())
                Outcome.Success(BillingOverview())
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(1))
            assertEquals(listOf(33), shown)
            coVerify(exactly = 2) { access.refreshForSession(101, any()) }
        }

    @Test fun taskReadNetworkFailureRetriesAndFetchesFreshTask() =
        runTest {
            coEvery { api.task(22, 33) } throws IOException("offline")
            assertEquals(ReminderDeliveryOutcome.Retry, deliver())
            assertTrue(shown.isEmpty())
            coEvery { api.task(22, 33) } returns task
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(1))
            assertEquals(listOf(33), shown)
            coVerify(exactly = 2) { access.refreshForSession(101, any()) }
        }

    @Test fun serverOutageRetriesButForbiddenAndMissingTasksDoNot() =
        runTest {
            listOf(
                503 to ReminderDeliveryOutcome.Retry,
                403 to ReminderDeliveryOutcome.Complete,
                404 to ReminderDeliveryOutcome.Complete,
            ).forEach {
                coEvery { api.task(22, 33) } throws HttpException(Response.error<KanbanTask>(it.first, "{}".toResponseBody()))
                assertEquals(it.second, deliver())
            }
            assertTrue(shown.isEmpty())
        }

    @Test fun denialAndTerminalFailuresDoNotRetryOrFetchTask() =
        runTest {
            listOf(AppError.Access("Denied"), AppError.Authentication("Signed out", true), AppError.Network("Permanent", false)).forEach {
                coEvery { access.refreshForSession(101, any()) } returns Outcome.Failure(it)
                assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            }
            assertTrue(shown.isEmpty())
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test fun expiredAndForeignEnvironmentMessagesDoNotReadPrivateData() =
        runTest {
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(request = reminder.copy(expiresAt = now)))
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(request = reminder.copy(environment = "production")))
            coVerify(exactly = 0) { access.refreshForSession(101, any()) }
        }

    @Test fun signedOutAndDifferentAccountNeverRetryOrRead() =
        runTest {
            listOf(SessionState.SignedOut, authenticated(202)).forEach {
                sessionState.value = it
                assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            }
            coVerify(exactly = 0) { access.refreshForSession(101, any()) }
            assertTrue(shown.isEmpty())
        }

    @Test fun signOutDuringTaskReadStopsDisplayBeforeProviderCleanupFinishes() =
        runTest {
            coEvery { api.task(22, 33) } coAnswers {
                every { session.retiringGeneration } returns 1L
                task
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            assertTrue(shown.isEmpty())
            coVerify(exactly = 1) { access.refreshForSession(101, any()) }
            coVerify(exactly = 1) { api.task(any(), any()) }
        }

    @Test fun failedSignOutDoesNotAttemptToRestoreTheLockedSession() =
        runTest {
            sessionState.value = SessionState.Locked(null, "Sign out again", signOutPending = true)
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            coVerify(exactly = 0) { session.refresh(any()) }
            coVerify(exactly = 0) { access.refreshForSession(101, any()) }
        }

    @Test fun accountSwitchDuringNetworkFailureStopsRetry() =
        runTest {
            coEvery { access.refreshForSession(101, any()) } coAnswers {
                sessionState.value = authenticated(202)
                Outcome.Failure(AppError.Network("Offline"))
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
        }

    @Test fun sameAccountReplacementDuringRefreshCannotUseOldAuthority() =
        runTest {
            coEvery { access.refreshForSession(101, any()) } coAnswers {
                generation++
                Outcome.Success(BillingOverview())
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            coVerify(exactly = 0) { api.task(any(), any()) }
            assertTrue(shown.isEmpty())
        }

    @Test fun accountSwitchDuringTaskReadCannotPublish() =
        runTest {
            coEvery { api.task(22, 33) } coAnswers {
                sessionState.value = authenticated(202)
                task
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            assertTrue(shown.isEmpty())
        }

    @Test fun publicationGuardRejectsAuthorityLostWhileWaitingToNotify() =
        runTest {
            var checked = false
            coordinator.deliver(reminder, 0) { _, owns ->
                assertTrue(owns())
                accessState.value = AccessState.Denied("Revoked")
                assertFalse(owns())
                checked = true
            }
            assertTrue(checked)
        }

    @Test fun archivedFinishedAndWrongTasksCannotPublish() =
        runTest {
            listOf(
                task.copy(isArchived = true),
                task.copy(finishedAt = InstantValue(Instant.parse("2026-11-15T00:00:00Z"))),
                task.copy(id = 44),
            ).forEach {
                coEvery { api.task(22, 33) } returns it
                assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            }
            assertTrue(shown.isEmpty())
        }

    @Test fun retryIsBoundedAndStopsAtExpiry() =
        runTest {
            coEvery { access.refreshForSession(101, any()) } returns Outcome.Failure(AppError.Network("Offline"))
            assertEquals(ReminderDeliveryOutcome.Retry, deliver(3))
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(4))
            now = reminder.expiresAt
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(1))
        }

    @Test fun expiredDuringRequestDoesNotRetryOrPublish() =
        runTest {
            coEvery { api.task(22, 33) } coAnswers {
                now = reminder.expiresAt
                throw IOException("Late failure")
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            assertTrue(shown.isEmpty())
        }

    @Test fun hungValidationTimesOutAndRetries() =
        runTest {
            coEvery { access.refreshForSession(101, any()) } coAnswers { awaitCancellation() }
            assertEquals(ReminderDeliveryOutcome.Retry, deliver())
            assertEquals(90_000, testScheduler.currentTime)
            assertTrue(shown.isEmpty())
        }

    @Test fun externalCancellationIsNotSwallowed() =
        runTest {
            coEvery { api.task(22, 33) } throws CancellationException("Stopped")
            var cancelled = false
            try {
                deliver()
            } catch (_: CancellationException) {
                cancelled = true
            }
            assertTrue(cancelled)
            assertTrue(shown.isEmpty())
        }

    @Test fun coldSessionMustRestoreBeforeFreshAccessValidation() =
        runTest {
            sessionState.value = SessionState.Restoring
            coEvery { session.restore(any()) } coAnswers { sessionState.value = authenticated(101) }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            coVerify(exactly = 1) { session.restore(any()) }
            coVerify(exactly = 1) { access.refreshForSession(101, any()) }
            assertEquals(listOf(33), shown)
        }

    @Test fun coldRestoreOutageRetriesLockedSessionAndRevalidatesAfterRecovery() =
        runTest {
            sessionState.value = SessionState.Restoring
            coEvery { session.restore(any()) } coAnswers { sessionState.value = SessionState.Locked(null, "Offline") }
            coEvery { session.refresh(any()) } returns Outcome.Failure(AppError.Network("DNS"))
            assertEquals(ReminderDeliveryOutcome.Retry, deliver())
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(4))
            coVerify(exactly = 0) { access.refreshForSession(101, any()) }
            coVerify(exactly = 0) { api.task(any(), any()) }
            coEvery { session.refresh(any()) } coAnswers {
                sessionState.value = authenticated(101)
                Outcome.Success(AuthUser(101, "Test", "test@example.test"))
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(1))
            assertEquals(listOf(33), shown)
            coVerify(exactly = 1) { access.refreshForSession(101, any()) }
        }

    @Test fun lockedSessionCannotReadForDifferentAccountOrTerminalRefresh() =
        runTest {
            sessionState.value = SessionState.Locked(AuthUser(202, "Other", "other@example.test"), "Offline")
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            coVerify(exactly = 0) { session.refresh(any()) }
            sessionState.value = SessionState.Locked(null, "Offline")
            coEvery { session.refresh(any()) } returns Outcome.Failure(AppError.Authentication("Revoked", true))
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            coEvery { session.refresh(any()) } coAnswers {
                sessionState.value = authenticated(202)
                Outcome.Success(AuthUser(202, "Other", "other@example.test"))
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            coVerify(exactly = 0) { access.refreshForSession(101, any()) }
            assertTrue(shown.isEmpty())
        }

    @Test fun cooldownAndTaskRateLimitsRetryWithinBudgetAndRevalidate() =
        runTest {
            coEvery { access.refreshForSession(101, any()) } returns Outcome.Failure(AppError.RateLimited(120_000))
            assertEquals(ReminderDeliveryOutcome.RateLimited(120_000), deliver())
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(4))
            coVerify(exactly = 0) { api.task(any(), any()) }
            coEvery { access.refreshForSession(101, any()) } returns Outcome.Success(BillingOverview())
            coEvery { api.task(22, 33) } throws HttpException(Response.error<KanbanTask>(429, "{}".toResponseBody()))
            assertEquals(ReminderDeliveryOutcome.RateLimited(60_000), deliver(1))
            assertTrue(shown.isEmpty())
            coEvery { api.task(22, 33) } returns task
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(2))
            assertEquals(listOf(33), shown)
        }

    @Test fun replacementSessionDuringTimeoutOrNetworkFailureDoesNotRetry() =
        runTest {
            coEvery { access.refreshForSession(101, any()) } coAnswers {
                generation++
                awaitCancellation()
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            assertEquals(90_000, testScheduler.currentTime)
            coEvery { access.refreshForSession(101, any()) } coAnswers {
                generation++
                Outcome.Failure(AppError.Network("Offline"))
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            coVerify(exactly = 0) { api.task(any(), any()) }
            assertTrue(shown.isEmpty())
        }

    @Test fun sameAccountSignInDuringRestoreOrLockedRecoveryCannotAdoptNewAuthority() =
        runTest {
            sessionState.value = SessionState.Restoring
            coEvery { session.restore(any()) } coAnswers {
                generation++
                sessionState.value = authenticated(101)
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            sessionState.value = SessionState.Locked(null, "Offline")
            coEvery { session.refresh(any()) } coAnswers {
                generation++
                sessionState.value = authenticated(101)
                Outcome.Success(AuthUser(101, "Test", "test@example.test"))
            }
            assertEquals(ReminderDeliveryOutcome.Complete, deliver())
            coVerify(exactly = 0) { access.refreshForSession(101, any()) }
            coVerify(exactly = 0) { api.task(any(), any()) }
            assertTrue(shown.isEmpty())
        }

    @Test fun workerGenerationCapturedBeforeCooldownCannotAdoptReplacementAfterWaiting() =
        runTest {
            val workerGeneration = generation
            generation++
            val outcome = coordinator.deliver(reminder, 1, workerGeneration) { _, _ -> error("Must not publish") }
            assertEquals(ReminderDeliveryOutcome.Complete, outcome)
            coVerify(exactly = 0) { session.restore(any()) }
            coVerify(exactly = 0) { access.refreshForSession(101, any()) }
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test fun laterAttemptRequiresFreshSameAccountAuthorityAndCurrentTaskAfterSignIn() =
        runTest {
            coEvery { access.refreshForSession(101, any()) } returns Outcome.Failure(AppError.Network("Offline"))
            assertEquals(ReminderDeliveryOutcome.Retry, deliver())
            generation++
            sessionState.value = authenticated(101)
            coEvery { access.refreshForSession(101, any()) } returns Outcome.Success(BillingOverview())
            coEvery { api.task(22, 33) } returns task.copy(title = "Current task after sign-in")
            var title: String? = null
            assertEquals(
                ReminderDeliveryOutcome.Complete,
                coordinator.deliver(reminder, 1) { current, owns ->
                    if (owns()) title = current.title
                },
            )
            assertEquals("Current task after sign-in", title)
            coVerify(exactly = 2) { access.refreshForSession(101, any()) }
            coVerify(exactly = 1) { api.task(22, 33) }
            generation++
            sessionState.value = authenticated(202)
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(2))
            coVerify(exactly = 2) { access.refreshForSession(101, any()) }
            coVerify(exactly = 1) { api.task(22, 33) }
        }

    @Test fun exhaustedAttemptsCannotValidateOrPublishEvenWhenServicesAreHealthy() =
        runTest {
            listOf(-1, 5, Int.MAX_VALUE).forEach { attempt ->
                assertEquals(ReminderDeliveryOutcome.Complete, deliver(attempt))
            }
            coVerify(exactly = 0) { session.restore(any()) }
            coVerify(exactly = 0) { access.refreshForSession(101, any()) }
            coVerify(exactly = 0) { api.task(any(), any()) }
            assertTrue(shown.isEmpty())
            assertEquals(ReminderDeliveryOutcome.Complete, deliver(4))
            assertEquals(listOf(33), shown)
        }

    private suspend fun deliver(
        attempt: Int = 0,
        request: ReminderRequest = reminder,
    ) = coordinator.deliver(request, attempt) { item, owns -> if (owns()) shown.add(item.id) }

    private fun authenticated(id: Int) = SessionState.Authenticated(AuthUser(id, "Test", "test@example.test"), generation)
}
