package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRecoveryStore
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.AccountDeletionStart
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AccountDeletionCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.AccountDeletionOperationWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

class AccountDeletionRecoveryTest {
    @Test fun `account switch while resolving legacy capabilities sends no deletion`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.deletionCapabilities() } answers {
                fixture.switchAccount()
                Response.error(404, "".toResponseBody())
            }
            assertTrue(fixture.repository.begin("DELETE", null) is Outcome.Failure)
            coVerify(exactly = 0) { fixture.api.deleteAccount(any(), any()) }
            coVerify(exactly = 0) { fixture.api.beginDeletion(any(), any()) }
        }

    @Test fun `account switch while persisting recovery sends no deletion`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.store.write(any()) } answers {
                fixture.saved = firstArg()
                fixture.switchAccount()
            }
            assertTrue(fixture.repository.begin("DELETE", null) is Outcome.Failure)
            coVerify(exactly = 0) { fixture.api.beginDeletion(any(), any()) }
        }

    @Test fun `modern mutations carry the initiating account bearer`() =
        runTest {
            val fixture = Fixture()
            assertTrue(fixture.repository.begin("DELETE", null) is Outcome.Success)
            coVerify(exactly = 1) { fixture.api.beginDeletion(any(), "Bearer account-one-token") }
            coVerify(exactly = 1) { fixture.api.acknowledgeDeletion(any(), "Bearer account-one-token") }
        }

    @Test fun `receipt is saved before acknowledgement and pending never completes`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.acknowledgeDeletion(any(), any()) } answers {
                assertEquals("receipt", fixture.saved?.statusReceipt)
                assertEquals("operation", fixture.saved?.operationId)
                pending
            }
            val result = fixture.repository.begin("DELETE", null)
            assertTrue(result is Outcome.Success && result.value is AccountDeletionStart.Accepted)
            assertNotNull(fixture.saved)
            coVerify(exactly = 1) { fixture.api.beginDeletion(any(), any()) }
            coVerify(exactly = 1) { fixture.api.acknowledgeDeletion(any(), any()) }
        }

    @Test fun `lost begin reply retains unknown marker and refuses another create`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.beginDeletion(any(), any()) } throws IOException("lost response")
            assertTrue(fixture.repository.begin("DELETE", null) is Outcome.Failure)
            assertNotNull(fixture.saved)
            assertTrue(fixture.repository.begin("DELETE", null) is Outcome.Failure)
            coVerify(exactly = 1) { fixture.api.beginDeletion(any(), any()) }
            coVerify(exactly = 0) { fixture.api.acknowledgeDeletion(any(), any()) }
        }

    @Test fun `failed secure receipt write cannot start destructive work`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.store.write(match { it.statusReceipt != null }) } throws IOException("secure store unavailable")
            assertTrue(fixture.repository.begin("DELETE", null) is Outcome.Failure)
            coVerify(exactly = 0) { fixture.api.acknowledgeDeletion(any(), any()) }
        }

    @Test fun `missing current does not erase an uncertain request`() =
        runTest {
            val fixture = Fixture()
            fixture.saved = fixture.recovery().copy(operationId = null, statusReceipt = null)
            coEvery { fixture.api.currentDeletion() } returns
                Response.error(404, "{\"code\":\"account_deletion_operation_not_found\"}".toResponseBody())
            assertEquals(Outcome.Success(null), fixture.repository.current())
            assertNotNull(fixture.saved)
        }

    @Test fun `anonymous receipt status works after sign out and rejects another account`() =
        runTest {
            val fixture = Fixture()
            fixture.saved = fixture.recovery()
            fixture.sessionState.value = SessionState.SignedOut
            coEvery { fixture.api.deletionStatus(any()) } returns pending.copy(state = "completed", deleted = true, retryAfterSeconds = 0)
            assertTrue(fixture.repository.status(fixture.saved!!) is Outcome.Success)
            fixture.sessionState.value = SessionState.Authenticated(AuthUser(2, "Other", "other@example.test"))
            assertTrue(fixture.repository.status(fixture.saved!!) is Outcome.Failure)
            coVerify(exactly = 1) { fixture.api.deletionStatus(any()) }
        }

    @Test fun `ack unauthorized checks receipt rather than assuming deletion`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.acknowledgeDeletion(any(), any()) } throws HttpException(Response.error<Unit>(401, "".toResponseBody()))
            coEvery { fixture.api.deletionStatus(any()) } returns pending
            assertTrue(fixture.repository.begin("DELETE", null) is Outcome.Success)
            coVerify(exactly = 1) { fixture.api.deletionStatus(any()) }
        }

    @Test fun `only absent capability falls back not a dependency or coded notfound`() =
        runTest {
            for (status in listOf(401, 403, 503, 404)) {
                val fixture = Fixture()
                coEvery { fixture.api.deletionCapabilities() } returns Response.error(status, "{\"code\":\"unavailable\"}".toResponseBody())
                assertTrue(fixture.repository.begin("DELETE", null) is Outcome.Failure)
                coVerify(exactly = 0) { fixture.api.deleteAccount(any(), any()) }
            }
            val old = Fixture()
            coEvery { old.api.deletionCapabilities() } returns Response.error(404, "".toResponseBody())
            coEvery { old.api.deleteAccount(any(), any()) } returns AccountDeletionResult(true)
            val result = old.repository.begin("DELETE", null)
            assertTrue(result is Outcome.Success && result.value is AccountDeletionStart.LegacyCompleted)
            coVerify(exactly = 0) { old.api.beginDeletion(any(), any()) }
        }

    @Test fun `expired receipt and cooldown make no network request`() =
        runTest {
            val fixture = Fixture()
            assertTrue(fixture.repository.status(fixture.recovery().copy(createdAtMillis = 0)) is Outcome.Failure)
            assertTrue(
                fixture.repository.status(fixture.recovery().copy(retryAtMillis = System.currentTimeMillis() + 30_000)) is Outcome.Failure,
            )
            coVerify(exactly = 0) { fixture.api.deletionStatus(any()) }
        }

    private class Fixture {
        val api = mockk<KanbanApiService>()
        val sessionState = MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(1, "Test", "test@example.test")))
        private val sessions =
            mockk<SessionRepository> {
                every { state } returns sessionState
                every { generation } returns 1
                every { currentAccessToken() } returns "account-one-token"
            }
        val store = mockk<AccountDeletionRecoveryStore>()
        var saved: AccountDeletionRecovery? = null
        private val environment =
            EnvironmentConfig("development", "https://api.example.test", "https://example.test", "test", "test", false)
        val repository =
            DefaultAccountDeletionRepository(
                api,
                RepositorySupport(sessions, mockk<AccessRepository>(relaxed = true), environment, NetworkErrorMapper()),
                sessions,
                DeletionRecoveryPersistence(store, environment),
                DefaultDeletionRecoverySignals(),
                mockk(relaxed = true),
            )

        init {
            coEvery { store.read(any(), any()) } answers
                { saved?.takeIf { secondArg<Int?>() == null || it.accountId == secondArg<Int?>() } }
            coEvery { store.write(any()) } answers { saved = firstArg() }
            coEvery { api.deletionCapabilities() } returns Response.success(AccountDeletionCapabilitiesWire(1, true))
            coEvery { api.beginDeletion(any(), any()) } returns pending
            coEvery { api.acknowledgeDeletion(any(), any()) } returns pending
        }

        fun recovery() = AccountDeletionRecovery(environment.apiBaseUrl, 1, "operation", "receipt", System.currentTimeMillis(), 0)

        fun switchAccount() {
            sessionState.value = SessionState.Authenticated(AuthUser(2, "Other", "other@example.test"))
        }
    }

    private companion object {
        val pending = AccountDeletionOperationWire("operation", "pending", false, null, 30, "receipt")
    }
}
