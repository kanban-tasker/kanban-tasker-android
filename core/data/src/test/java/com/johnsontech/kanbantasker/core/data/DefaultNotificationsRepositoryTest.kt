package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.PushConfig
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.NotificationPushConfigWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DefaultNotificationsRepositoryTest {
    private val session =
        mockk<SessionRepository> {
            every { state } returns MutableStateFlow(SessionState.Authenticated(AuthUser(7, "Tester", "tester@example.test")))
            every { generation } returns 1L
        }
    private val access =
        mockk<AccessRepository> {
            every { state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
            every { generation } returns 1L
        }
    private val api = mockk<KanbanApiService>()
    private val repository =
        DefaultNotificationsRepository(
            api,
            RepositorySupport(
                session,
                access,
                EnvironmentConfig("test", "https://api.example.test/", "https://example.test/", "test", "test", false),
                NetworkErrorMapper(),
            ),
        )

    @Test
    fun `registration and logout never adopt a different owner at the repository boundary`() =
        runTest {
            val owner = CollectionOwner("test", 7, 1L, 1L)
            val stale =
                listOf(
                    owner.copy(environment = "other"),
                    owner.copy(accountId = 8),
                    owner.copy(sessionGeneration = 0L),
                    owner.copy(accessGeneration = 0L),
                )
            for (expected in stale) {
                assertTrue(repository.registerFcm("token", "device", "name", expected) is Outcome.Failure)
                assertTrue(repository.unregisterFcm("device", expected) is Outcome.Failure)
            }

            coVerify(exactly = 0) { api.registerPushEndpoint(any()) }
            coVerify(exactly = 0) { api.unregisterPushEndpoint(any()) }
        }

    @Test
    fun `disabled FCM stays unconfigured even when web push is ready`() =
        runTest {
            coEvery { api.pushConfig() } returns wire(fcmEnabled = false, fcmReady = false)

            assertEquals(Outcome.Success(PushConfig(false, emptyList())), repository.config())
        }

    @Test
    fun `enabled but unready FCM preserves provider so callers can retry`() =
        runTest {
            coEvery { api.pushConfig() } returns wire(fcmEnabled = true, fcmReady = false)

            assertEquals(Outcome.Success(PushConfig(false, listOf("fcm"))), repository.config())
        }

    @Test
    fun `ready FCM maps to an eligible provider`() =
        runTest {
            coEvery { api.pushConfig() } returns wire(fcmEnabled = true, fcmReady = true)

            assertEquals(Outcome.Success(PushConfig(true, listOf("fcm"))), repository.config())
        }

    @Test
    fun `availability network failure is not mapped to disabled`() =
        runTest {
            coEvery { api.pushConfig() } throws IOException("offline")

            assertTrue(repository.config() is Outcome.Failure)
        }

    private fun wire(
        fcmEnabled: Boolean,
        fcmReady: Boolean,
    ) = NotificationPushConfigWire(
        webPushEnabled = true,
        webPushReady = true,
        webPushPublicKey = "test-key",
        serviceWorkerPath = "/service-worker.js",
        apnsEnabled = false,
        fcmEnabled = fcmEnabled,
        fcmReady = fcmReady,
    )
}
