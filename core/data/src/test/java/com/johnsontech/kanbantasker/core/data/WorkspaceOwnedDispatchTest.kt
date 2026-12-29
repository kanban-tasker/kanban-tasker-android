package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class WorkspaceOwnedDispatchTest {
    private val current = CollectionOwner("development", 7, 2, 3)
    private val session = mockk<SessionRepository>()
    private val access = mockk<AccessRepository>()
    private val api = mockk<KanbanApiService>()
    private val cache = mockk<DocumentCache>(relaxed = true)
    private val environment = EnvironmentConfig("development", "http://localhost/", "http://localhost/", "test", "test", false)
    private val support = RepositorySupport(session, access, environment, NetworkErrorMapper())
    private val repository by lazy { DefaultWorkspaceRepository(session, access, cache, api, support, SessionWorkspaceSelection()) }

    init {
        every { session.state } returns MutableStateFlow(SessionState.Authenticated(AuthUser(7, "Tester", "test@example.com")))
        every { session.generation } returns current.sessionGeneration
        every { access.state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
        every { access.generation } returns current.accessGeneration
    }

    @Test fun `replaced owner at startup handoff cannot dispatch selection or create`() =
        runTest {
            val replaced =
                listOf(
                    current.copy(accountId = 8),
                    current.copy(sessionGeneration = 1),
                    current.copy(accessGeneration = 2),
                    current.copy(environment = "staging"),
                )
            replaced.forEach { owner ->
                assertTrue(repository.selectOwned(owner, 41) is Outcome.Failure)
                assertTrue(repository.ensureDefaultWorkspace(owner) is Outcome.Failure)
            }
            assertEquals(null, repository.selectedWorkspaceId.value)
            coVerify(exactly = 0) { api.workspace(any()) }
            coVerify(exactly = 0) { api.ensureDefaultWorkspace() }
            coVerify(exactly = 0) { cache.put(any(), any(), any<Workspace>(), any(), any()) }
        }

    @Test fun `matching pinned authority creates and selects without full enumeration`() =
        runTest {
            val workspace = Workspace(41, "Current startup")
            coEvery { api.ensureDefaultWorkspace() } returns workspace
            coEvery { api.workspace(41) } returns workspace
            assertTrue(repository.ensureDefaultWorkspace(current) is Outcome.Success)
            assertTrue(repository.selectOwned(current, 41) is Outcome.Success)
            assertEquals(41, repository.selectedWorkspaceId.value)
            coVerify(exactly = 1) { api.ensureDefaultWorkspace() }
            coVerify(exactly = 1) { api.workspace(41) }
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    @Test fun `authority 503 retries default exactly once and can select the server winner`() =
        runTest {
            val winner = Workspace(88, "Existing workspace")
            coEvery { api.ensureDefaultWorkspace() } throws problem(503, AUTHORITY) andThen winner
            coEvery { api.workspace(winner.id) } returns winner
            assertEquals(Outcome.Success(winner), repository.ensureDefaultWorkspace(current))
            assertTrue(repository.selectOwned(current, winner.id) is Outcome.Success)
            assertEquals(winner.id, repository.selectedWorkspaceId.value)
            coVerify(exactly = 2) { api.ensureDefaultWorkspace() }
            coVerify(exactly = 0) { api.createWorkspace(any()) }
        }

    @Test fun `second authority failure returns to manual retry`() =
        runTest {
            coEvery { api.ensureDefaultWorkspace() } coAnswers { throw problem(503, AUTHORITY) }
            assertTrue(repository.ensureDefaultWorkspace(current) is Outcome.Failure)
            coVerify(exactly = 2) { api.ensureDefaultWorkspace() }
            assertEquals(null, repository.selectedWorkspaceId.value)
        }

    @Test fun `plan denial and unrelated outages do not retry`() =
        runTest {
            coEvery { api.ensureDefaultWorkspace() } throws problem(402, AUTHORITY) andThenThrows
                problem(503, "billing_service_unavailable")
            assertTrue(repository.ensureDefaultWorkspace(current) is Outcome.Failure)
            assertTrue(repository.ensureDefaultWorkspace(current) is Outcome.Failure)
            coVerify(exactly = 2) { api.ensureDefaultWorkspace() }
            coVerify(exactly = 0) { api.createWorkspace(any()) }
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `account switch during backoff prevents second dispatch`() =
        runTest {
            coEvery { api.ensureDefaultWorkspace() } coAnswers { throw problem(503, AUTHORITY) }
            val result = async { repository.ensureDefaultWorkspace(current) }
            runCurrent()
            every { session.generation } returns current.sessionGeneration + 1
            assertTrue(result.await() is Outcome.Failure)
            coVerify(exactly = 1) { api.ensureDefaultWorkspace() }
        }

    private fun problem(
        status: Int,
        code: String,
    ) = HttpException(Response.error<Workspace>(status, """{"code":"$code"}""".toResponseBody()))

    private companion object {
        const val AUTHORITY = "billing_cache_authority_unavailable"
    }
}
