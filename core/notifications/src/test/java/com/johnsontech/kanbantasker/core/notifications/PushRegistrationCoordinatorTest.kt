package com.johnsontech.kanbantasker.core.notifications

import android.content.Context
import android.content.SharedPreferences
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.NotificationsRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.PushConfig
import com.johnsontech.kanbantasker.core.model.PushEndpoint
import com.johnsontech.kanbantasker.core.model.SessionState
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
class PushRegistrationCoordinatorTest {
    @Before
    fun mockNotificationCleanup() {
        mockkObject(NotificationPresenter)
        every { NotificationPresenter.retainOwner(any(), any()) } returns Unit
        every { NotificationPresenter.redactForRevalidation(any(), any()) } returns Unit
    }

    @After
    fun clearNotificationMocks() {
        unmockkObject(NotificationPresenter)
    }

    private val stored = mutableMapOf("installation_id" to "installation-1")
    private val editor = mockk<SharedPreferences.Editor>(relaxed = true)
    private val preferences = mockk<SharedPreferences>()
    private val context = mockk<Context>()
    private val sessionState = MutableStateFlow<SessionState>(authenticated(101))
    private val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
    private val sessionGeneration = AtomicLong(1)
    private val accessGeneration = AtomicLong(1)
    private val owner = CollectionOwner("test", 101, 1L, 1L)
    private val sessionRepository =
        mockk<SessionRepository> {
            every { state } returns sessionState
            every { retiringGeneration } returns null
            every { generation } answers { sessionGeneration.get() }
        }
    private val accessRepository =
        mockk<AccessRepository> {
            every { state } returns accessState
            every { generation } answers { accessGeneration.get() }
        }
    private val notificationsRepository = mockk<NotificationsRepository>()
    private val scheduler = mockk<PushRegistrationScheduler>(relaxed = true)

    init {
        coEvery { notificationsRepository.config() } returns Outcome.Success(PushConfig(true, listOf("fcm")))
        every { context.getSharedPreferences("push_registration", Context.MODE_PRIVATE) } returns preferences
        every { preferences.getString(any(), any()) } answers { stored[firstArg()] ?: secondArg() }
        every { preferences.edit() } returns editor
        every { editor.putString(any(), any()) } answers {
            stored[firstArg()] = secondArg()
            editor
        }
        every { editor.remove(any()) } answers {
            stored.remove(firstArg())
            editor
        }
    }

    @Test
    fun `new token schedules a follow up even if another registration is in flight`() {
        coordinator().scheduleRegistration()
        verify(exactly = 1) { scheduler.enqueue(tokenChanged = true) }
    }

    @Test
    fun `cold registration restores user and checks access without an activity`() =
        runTest {
            sessionState.value = SessionState.Restoring
            accessState.value = AccessState.Loading
            coEvery { sessionRepository.restore(1L) } coAnswers { sessionState.value = authenticated(101) }
            coEvery { accessRepository.refreshForSession(101, 1L) } coAnswers {
                accessState.value = AccessState.Granted(BillingOverview())
                Outcome.Success(BillingOverview())
            }
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } returns Outcome.Success(PushEndpoint(1, "fcm"))

            val outcome = coordinator().registerFromWorker { "rotated" }

            assertEquals(PushRegistrationAttempt.Succeeded, outcome)
            coVerify(exactly = 1) { notificationsRepository.registerFcm("rotated", "installation-1", any(), owner) }
        }

    @Test
    fun `cold registration retries temporary failures and stops on denied access or pending sign out`() =
        runTest {
            val push = coordinator()
            accessState.value = AccessState.Loading
            coEvery { accessRepository.refreshForSession(101, 1L) } coAnswers {
                accessState.value = AccessState.Unavailable("offline")
                Outcome.Failure(AppError.Network("offline"))
            }
            assertEquals(PushRegistrationAttempt.RetryableFailure, push.registerFromWorker { "unused" })
            accessState.value = AccessState.Denied("denied")
            assertEquals(PushRegistrationAttempt.NotEligible, push.registerFromWorker { "unused" })
            accessState.value = AccessState.Loading
            sessionState.value = SessionState.Locked(null, "storage unavailable", signOutPending = true)
            assertEquals(PushRegistrationAttempt.NotEligible, push.registerFromWorker { "unused" })
            sessionState.value = SessionState.SignedOut
            assertEquals(PushRegistrationAttempt.NotEligible, push.registerFromWorker { "unused" })
            coVerify(exactly = 0) { sessionRepository.refresh(any()) }
            coVerify(exactly = 0) { notificationsRepository.config() }
            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
        }

    @Test
    fun `provider cleanup stops registration including token rotations but allows the retiring endpoint to be removed`() =
        runTest {
            stored["registered_fcm_token"] = "old"
            val notificationScope = mockk<NotificationCoroutineScope> { every { value } returns backgroundScope }
            every { NotificationPresenter.createChannels(context) } returns Unit
            every { sessionRepository.retiringGeneration } returns 1L
            coEvery { notificationsRepository.unregisterFcm("installation-1", owner) } returns Outcome.Success(Unit)
            val push = coordinator(notificationScope)
            push.start()
            runCurrent()
            push.onForeground()
            push.scheduleRegistration()
            assertEquals(PushRegistrationAttempt.NotEligible, push.registerFromWorker { error("Retiring session") })
            push.unregisterBeforeLogout(1L)
            assertNull(stored["registered_fcm_token"])
            verify(exactly = 0) { scheduler.enqueue(any()) }
            coVerify(exactly = 0) { notificationsRepository.config() }
            coVerify(exactly = 1) { notificationsRepository.unregisterFcm("installation-1", owner) }
        }

    @Test
    fun `a registration completing during provider cleanup cannot restore a cleared marker`() =
        runTest {
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } coAnswers {
                every { sessionRepository.retiringGeneration } returns 1L
                Outcome.Success(PushEndpoint(1, "fcm"))
            }
            assertEquals(PushRegistrationAttempt.NotEligible, coordinator().registerFromWorker { "outgoing" })
            assertNull(stored["registered_fcm_token"])
        }

    @Test
    fun `a worker starting while logout clears storage cannot refresh access or register the retiring user`() =
        runTest {
            val push = coordinator()
            sessionGeneration.incrementAndGet()
            assertEquals(PushRegistrationAttempt.NotEligible, push.registerFromWorker { error("Stale token load") })
            assertEquals(PushRegistrationAttempt.NotEligible, push.register("outgoing"))
            accessState.value = AccessState.Loading
            assertEquals(PushRegistrationAttempt.NotEligible, push.registerFromWorker { error("Stale token load") })
            coVerify(exactly = 0) { accessRepository.refreshForSession(any(), any()) }
            coVerify(exactly = 0) { notificationsRepository.config() }
            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
        }

    @Test
    fun `cold registration stops if a different session takes over during restore`() =
        runTest {
            sessionState.value = SessionState.Restoring
            coEvery { sessionRepository.restore(1L) } coAnswers {
                sessionState.value = authenticated(202, sessionGeneration.incrementAndGet())
            }

            assertEquals(PushRegistrationAttempt.NotEligible, coordinator().registerFromWorker { "unused" })

            coVerify(exactly = 0) { notificationsRepository.config() }
            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
        }

    @Test
    fun `startup grant and details register once but foreground and restored access still register`() =
        runTest {
            val scope = mockk<NotificationCoroutineScope> { every { value } returns backgroundScope }
            every { NotificationPresenter.createChannels(context) } returns Unit
            accessState.value = AccessState.Granted(null)
            val coordinator = coordinator(scope)
            coordinator.start()
            runCurrent()
            accessState.value = AccessState.Granted(BillingOverview())
            runCurrent()
            verify(exactly = 1) { scheduler.enqueue() }
            coordinator.onForeground()
            accessState.value = AccessState.Unavailable("offline")
            runCurrent()
            accessState.value = AccessState.Granted(BillingOverview())
            runCurrent()
            verify(exactly = 3) { scheduler.enqueue() }
        }

    @Test
    fun `startup registration cannot suppress a different account or generation`() =
        runTest {
            val scope = mockk<NotificationCoroutineScope> { every { value } returns backgroundScope }
            every { NotificationPresenter.createChannels(context) } returns Unit
            accessState.value = AccessState.Granted(null)
            coordinator(scope).start()
            runCurrent()
            sessionGeneration.incrementAndGet()
            sessionState.value = authenticated(102, 2)
            accessState.value = AccessState.Granted(BillingOverview())
            runCurrent()
            verify(exactly = 2) { scheduler.enqueue() }
            verify { NotificationPresenter.retainOwner(context, ReminderOwner(102, 2)) }
        }

    @Test
    fun `disabled FCM completes without loading a token or posting registration`() =
        runTest {
            coEvery { notificationsRepository.config() } returns Outcome.Success(PushConfig(false))
            var tokenLoads = 0

            val result =
                coordinator().registerToken {
                    tokenLoads += 1
                    "token-1"
                }

            assertEquals(PushRegistrationAttempt.NotEligible, result)
            assertEquals(0, tokenLoads)
            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
            assertNull(stored["registered_fcm_token"])
        }

    @Test
    fun `FCM absent from configured providers is skipped even if readiness is true`() =
        runTest {
            coEvery { notificationsRepository.config() } returns Outcome.Success(PushConfig(true, listOf("webpush")))

            assertEquals(PushRegistrationAttempt.NotEligible, coordinator().registerCurrentToken())

            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
        }

    @Test
    fun `enabled but not ready and failed availability retain retries without loading tokens`() =
        runTest {
            coEvery { notificationsRepository.config() } returnsMany
                listOf(
                    Outcome.Success(PushConfig(false, listOf("fcm"))),
                    Outcome.Failure(AppError.Network("temporary")),
                )
            var tokenLoads = 0
            val coordinator = coordinator()

            repeat(2) {
                assertEquals(
                    PushRegistrationAttempt.RetryableFailure,
                    coordinator.registerToken {
                        tokenLoads += 1
                        "token-1"
                    },
                )
            }

            assertEquals(0, tokenLoads)
            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
        }

    @Test
    fun `later availability check registers after FCM is enabled without restarting coordinator`() =
        runTest {
            coEvery { notificationsRepository.config() } returnsMany
                listOf(Outcome.Success(PushConfig(false)), Outcome.Success(PushConfig(true, listOf("fcm"))))
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } returns Outcome.Success(PushEndpoint(1, "fcm"))
            val coordinator = coordinator()

            assertEquals(PushRegistrationAttempt.NotEligible, coordinator.register("token-1"))
            assertEquals(PushRegistrationAttempt.Succeeded, coordinator.register("token-1"))

            coVerify(exactly = 2) { notificationsRepository.config() }
            coVerify(exactly = 1) { notificationsRepository.registerFcm("token-1", "installation-1", any(), owner) }
            assertEquals("token-1", stored["registered_fcm_token"])
        }

    @Test
    fun `provider disabled between preflight and registration stops the next retry`() =
        runTest {
            coEvery { notificationsRepository.config() } returnsMany
                listOf(Outcome.Success(PushConfig(true, listOf("fcm"))), Outcome.Success(PushConfig(false)))
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } returns
                Outcome.Failure(AppError.Network("unavailable"))
            val coordinator = coordinator()

            assertEquals(PushRegistrationAttempt.RetryableFailure, coordinator.register("token-1"))
            assertEquals(PushRegistrationAttempt.NotEligible, coordinator.register("token-1"))

            coVerify(exactly = 1) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
            assertNull(stored["registered_fcm_token"])
        }

    @Test
    fun `session change during availability skips token loading and registration`() =
        runTest {
            coEvery { notificationsRepository.config() } coAnswers {
                sessionGeneration.incrementAndGet()
                Outcome.Success(PushConfig(true, listOf("fcm")))
            }
            var tokenLoads = 0

            assertEquals(
                PushRegistrationAttempt.NotEligible,
                coordinator().registerToken {
                    tokenLoads += 1
                    "token-1"
                },
            )

            assertEquals(0, tokenLoads)
            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
        }

    @Test
    fun `worker retries a rotation after temporary access loss during token loading using a fresh grant`() =
        runTest {
            val push = coordinator()
            val result =
                push.registerFromWorker {
                    accessGeneration.incrementAndGet()
                    accessState.value = AccessState.Unavailable("offline")
                    "token-1"
                }

            assertEquals(PushRegistrationAttempt.RetryableFailure, result)
            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
            assertNull(stored["registered_fcm_token"])
            coEvery { accessRepository.refreshForSession(101, 1L) } coAnswers {
                accessState.value = AccessState.Granted(BillingOverview())
                Outcome.Success(BillingOverview())
            }
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } returns Outcome.Success(PushEndpoint(1, "fcm"))
            assertEquals(PushRegistrationAttempt.Succeeded, push.registerFromWorker { "token-2" })
            coVerify(exactly = 1) {
                notificationsRepository.registerFcm("token-2", "installation-1", any(), owner.copy(accessGeneration = 2L))
            }
            assertEquals("token-2", stored["registered_fcm_token"])
        }

    @Test
    fun `worker retries a lost grant even after recovery but stops on explicit denial`() =
        runTest {
            val push = coordinator()
            coEvery { notificationsRepository.config() } coAnswers {
                accessGeneration.incrementAndGet()
                Outcome.Success(PushConfig(true, listOf("fcm")))
            }
            assertEquals(PushRegistrationAttempt.RetryableFailure, push.registerFromWorker { error("Lost grant") })
            coEvery { notificationsRepository.config() } returns Outcome.Success(PushConfig(true, listOf("fcm")))
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } coAnswers {
                accessGeneration.incrementAndGet()
                accessState.value = AccessState.Denied("Denied")
                Outcome.Failure(AppError.Access("Denied"))
            }
            assertEquals(PushRegistrationAttempt.NotEligible, push.registerFromWorker { "denied" })
            assertNull(stored["registered_fcm_token"])
        }

    @Test
    fun `token loading failure retries but cancellation propagates`() =
        runTest {
            val coordinator = coordinator()

            assertEquals(PushRegistrationAttempt.RetryableFailure, coordinator.registerToken { error("temporary") })
            assertTrue(
                runCatching { coordinator.registerToken { throw CancellationException("cancelled") } }.exceptionOrNull()
                    is CancellationException,
            )
            coEvery { notificationsRepository.config() } throws CancellationException("cancelled")
            assertTrue(runCatching { coordinator.register("token-1") }.exceptionOrNull() is CancellationException)

            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
        }

    @Test
    fun `concurrent startup creates channels and collector once`() =
        runTest {
            val notificationScope = mockk<NotificationCoroutineScope> { every { value } returns backgroundScope }
            val coordinator = coordinator(notificationScope)
            val callers = Executors.newFixedThreadPool(4)
            val startTogether = CyclicBarrier(4)
            mockkObject(NotificationPresenter)
            try {
                every { NotificationPresenter.createChannels(context) } returns Unit
                every { NotificationPresenter.retainOwner(any(), any()) } returns Unit
                val starts =
                    List(4) {
                        callers.submit {
                            startTogether.await(5, TimeUnit.SECONDS)
                            coordinator.start()
                        }
                    }
                starts.forEach { it.get(5, TimeUnit.SECONDS) }
                runCurrent()

                verify(exactly = 1) { NotificationPresenter.createChannels(context) }
                verify(exactly = 1) { scheduler.enqueue() }
            } finally {
                callers.shutdownNow()
                unmockkObject(NotificationPresenter)
            }
        }

    @Test
    fun `foreground rechecks only after Firebase setup with current account and access`() =
        runTest {
            val notificationScope = mockk<NotificationCoroutineScope> { every { value } returns backgroundScope }
            val coordinator = coordinator(notificationScope)
            coordinator.onForeground()
            verify(exactly = 0) { scheduler.enqueue() }

            mockkObject(NotificationPresenter)
            try {
                every { NotificationPresenter.createChannels(context) } returns Unit
                every { NotificationPresenter.retainOwner(any(), any()) } returns Unit
                coordinator.start()
                coordinator.start()
                runCurrent()
                verify(exactly = 1) { scheduler.enqueue() }
                clearMocks(scheduler)

                coordinator.onForeground()
                verify(exactly = 1) { scheduler.enqueue() }
                clearMocks(scheduler)

                accessState.value = AccessState.Unavailable("offline")
                coordinator.onForeground()
                sessionState.value = SessionState.SignedOut
                accessState.value = AccessState.Granted(BillingOverview())
                coordinator.onForeground()
                verify(exactly = 0) { scheduler.enqueue() }
            } finally {
                unmockkObject(NotificationPresenter)
            }
        }

    @Test
    fun `temporary registration failure is retryable and token is not persisted`() =
        runTest {
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } returns
                Outcome.Failure(AppError.Network("temporary"))

            val result = coordinator().register("token-1")

            assertEquals(PushRegistrationAttempt.RetryableFailure, result)
            assertNull(stored["registered_fcm_token"])
        }

    @Test
    fun `successful registration persists token only while authority is unchanged`() =
        runTest {
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } returns
                Outcome.Success(PushEndpoint(1, "fcm"))
            assertEquals(PushRegistrationAttempt.Succeeded, coordinator().register("token-1"))
            assertEquals("token-1", stored["registered_fcm_token"])

            stored.remove("registered_fcm_token")
            coEvery { notificationsRepository.registerFcm(any(), any(), any(), any()) } coAnswers {
                sessionGeneration.incrementAndGet()
                Outcome.Success(PushEndpoint(2, "fcm"))
            }
            assertEquals(PushRegistrationAttempt.NotEligible, coordinator().register("token-2"))
            assertNull(stored["registered_fcm_token"])
        }

    @Test
    fun `account change while reading installation id cannot register for the replacement`() =
        runTest {
            every { preferences.getString("installation_id", null) } answers {
                sessionState.value = authenticated(202, sessionGeneration.incrementAndGet())
                "installation-1"
            }

            assertEquals(PushRegistrationAttempt.NotEligible, coordinator().register("outgoing"))

            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
        }

    @Test
    fun `late logout leaves the replacement session registration intact`() =
        runTest {
            stored["registered_fcm_token"] = "replacement"
            sessionGeneration.incrementAndGet()

            coordinator().unregisterBeforeLogout(1L)

            assertEquals("replacement", stored["registered_fcm_token"])
            verify(exactly = 0) { scheduler.cancel() }
            coVerify(exactly = 0) { notificationsRepository.unregisterFcm(any(), any()) }
        }

    @Test
    fun `logout clears local registration even when unregister fails`() =
        runTest {
            stored["registered_fcm_token"] = "token-1"
            coEvery { notificationsRepository.unregisterFcm("installation-1", owner) } returns
                Outcome.Failure(AppError.Network("offline"))

            coordinator().unregisterBeforeLogout(1L)

            assertNull(stored["registered_fcm_token"])
            verify(exactly = 1) { scheduler.cancel() }
            verify(exactly = 1) { NotificationPresenter.retainOwner(context, null) }
            coVerify(exactly = 1) { notificationsRepository.unregisterFcm("installation-1", owner) }
        }

    @Test
    fun `notification manager failure cannot prevent unregister`() =
        runTest {
            stored["registered_fcm_token"] = "old"
            every { NotificationPresenter.retainOwner(context, null) } throws IllegalStateException("unavailable")
            coEvery { notificationsRepository.unregisterFcm("installation-1", owner) } returns Outcome.Success(Unit)
            coordinator().unregisterBeforeLogout(1L)
            verify(exactly = 2) { NotificationPresenter.retainOwner(context, null) }
            coVerify(exactly = 1) { notificationsRepository.unregisterFcm("installation-1", owner) }
            assertNull(stored["registered_fcm_token"])
        }

    @Test
    fun `notification cleanup retry leaves a replacement session alone`() =
        runTest {
            stored["registered_fcm_token"] = "new"
            every { NotificationPresenter.retainOwner(context, null) } answers {
                sessionGeneration.incrementAndGet()
                error("unavailable")
            }
            coordinator().unregisterBeforeLogout(1L)
            verify(exactly = 1) { NotificationPresenter.retainOwner(context, null) }
            verify(exactly = 0) { scheduler.cancel() }
            assertEquals("new", stored["registered_fcm_token"])
        }

    @Test
    fun `session and access transitions retire displayed reminder ownership`() =
        runTest {
            val notificationScope = mockk<NotificationCoroutineScope> { every { value } returns backgroundScope }
            every { NotificationPresenter.createChannels(context) } returns Unit
            every { NotificationPresenter.retainOwner(any(), any()) } returns Unit
            coordinator(notificationScope).start()
            runCurrent()
            verify { NotificationPresenter.retainOwner(context, ReminderOwner(101, 1)) }
            sessionState.value = SessionState.SignedOut
            runCurrent()
            verify(exactly = 1) { NotificationPresenter.retainOwner(context, null) }
            sessionState.value = authenticated(202)
            runCurrent()
            verify { NotificationPresenter.retainOwner(context, ReminderOwner(202, 1)) }
            accessState.value = AccessState.Unavailable("offline")
            runCurrent()
            verify { NotificationPresenter.redactForRevalidation(context, ReminderOwner(202, 1)) }
            accessState.value = AccessState.Loading
            runCurrent()
            verify(exactly = 2) { NotificationPresenter.redactForRevalidation(context, ReminderOwner(202, 1)) }
            accessState.value = AccessState.Denied("access revoked")
            runCurrent()
            verify(exactly = 2) { NotificationPresenter.retainOwner(context, null) }
        }

    @Test
    fun `signed out registration is ineligible without a network call`() =
        runTest {
            sessionState.value = SessionState.SignedOut

            assertEquals(PushRegistrationAttempt.NotEligible, coordinator().register("token-1"))

            coVerify(exactly = 0) { notificationsRepository.config() }
            coVerify(exactly = 0) { notificationsRepository.registerFcm(any(), any(), any(), any()) }
            assertFalse(stored.containsKey("registered_fcm_token"))
        }

    private fun coordinator(notificationScope: NotificationCoroutineScope = NotificationCoroutineScope()) =
        PushRegistrationCoordinator(
            context,
            sessionRepository,
            accessRepository,
            notificationsRepository,
            scheduler,
            notificationScope,
            EnvironmentConfig("test", "https://api.example.test/", "https://example.test/", "test", "test", false),
        )

    private companion object {
        fun authenticated(
            accountId: Int,
            generation: Long = 1L,
        ): SessionState.Authenticated =
            SessionState.Authenticated(
                AuthUser(accountId, "User $accountId", "user$accountId@example.test"),
                generation,
            )
    }
}
