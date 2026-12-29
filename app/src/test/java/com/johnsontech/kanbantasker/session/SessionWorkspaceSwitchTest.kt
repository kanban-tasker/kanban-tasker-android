package com.johnsontech.kanbantasker.session

import com.johnsontech.kanbantasker.core.auth.DefaultSessionRepository
import com.johnsontech.kanbantasker.core.auth.SessionPersistence
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.data.DefaultWorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.data.DefaultWorkspaceRepository
import com.johnsontech.kanbantasker.core.data.RepositorySupport
import com.johnsontech.kanbantasker.core.data.SessionWorkspaceSelection
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.network.AuthRefreshRequest
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.KanbanSessionApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.WorkspaceCountsWire
import com.johnsontech.kanbantasker.core.network.WorkspacePageWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant

class SessionWorkspaceSwitchTest {
    private val selection = SessionWorkspaceSelection()
    private val sessionApi = mockk<KanbanSessionApiService>(relaxed = true)
    private val api = mockk<KanbanApiService>()
    private val errors = NetworkErrorMapper()
    private val sessions =
        DefaultSessionRepository(
            sessionApi,
            SessionPersistence(mockk(relaxed = true), Clock.systemUTC()),
            errors,
            mockk { every { name } returns "Test device" },
            mockk(relaxed = true),
            selection,
        )
    private val access =
        mockk<AccessRepository> {
            every { state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
            every { generation } returns 1L
        }
    private val environment = EnvironmentConfig("development", "http://localhost/", "http://localhost/", "test", "test", false)
    private val support = RepositorySupport(sessions, access, environment, errors)
    private val workspaces = DefaultWorkspaceRepository(sessions, access, mockk(relaxed = true), api, support, selection)
    private val bootstrap = WorkspaceBootstrapper(workspaces, DefaultWorkspaceCatalogRepository(sessions, access, api, support))

    @Test fun `logout then first sign-in never reads the previous workspace and ensures default once`() =
        runTest {
            selectOriginal()
            sessions.logout()
            assertNull(workspaces.selectedWorkspaceId.value)
            coEvery { sessionApi.exchangeMicrosoft(any(), any()) } returns session(2)
            assertTrue(sessions.exchangeMicrosoftToken("test", "tablet") is Outcome.Success)
            assertNull(workspaces.selectedWorkspaceId.value)
            page(emptyList())
            val created = Workspace(22, "Default Workspace")
            coEvery { api.ensureDefaultWorkspace() } returns created
            coEvery { api.workspace(22) } returns created
            repeat(2) { assertTrue(bootstrap.prepare() is Outcome.Success) }
            assertEquals(22, workspaces.selectedWorkspaceId.value)
            coVerify(exactly = 1) { api.workspace(11) }
            coVerify(exactly = 1) { api.ensureDefaultWorkspace() }
            coVerify(exactly = 0) { api.createWorkspace(any()) }
        }

    @Test fun `direct replacement picks the other accounts workspace and rejects a late old read`() =
        runTest {
            selectOriginal()
            val started = CompletableDeferred<Unit>()
            val response = CompletableDeferred<Workspace>()
            coEvery { api.workspace(12) } coAnswers {
                started.complete(Unit)
                response.await()
            }
            val lateSelection = async { workspaces.select(12) }
            started.await()
            assertTrue(sessions.replaceSession(session(2)) is Outcome.Success)
            assertNull(workspaces.selectedWorkspaceId.value)
            val existing = Workspace(22, "Existing")
            page(listOf(existing))
            coEvery { api.workspace(22) } returns existing
            assertTrue(bootstrap.prepare() is Outcome.Success)
            response.complete(Workspace(12, "Old"))
            assertTrue(lateSelection.await() is Outcome.Failure)
            assertEquals(22, workspaces.selectedWorkspaceId.value)
            coVerify(exactly = 1) { api.workspace(11) }
            coVerify(exactly = 0) { api.ensureDefaultWorkspace() }
        }

    @Test fun `refresh and same-account unlink retain selection but an explicit sign-in clears it`() =
        runTest {
            selectOriginal()
            coEvery { sessionApi.refreshSession(any<AuthRefreshRequest>()) } returns session(1).copy(accessToken = "rotated")
            assertTrue(sessions.refreshOwnedSession(requireNotNull(sessions.sessionSnapshot())))
            assertEquals(11, workspaces.selectedWorkspaceId.value)
            val beforeUnlink = sessions.generation
            assertTrue(sessions.replaceSession(session(1)) is Outcome.Success)
            assertTrue(sessions.generation > beforeUnlink)
            assertEquals(11, workspaces.selectedWorkspaceId.value)
            coEvery { sessionApi.exchangeMicrosoft(any(), any()) } returns session(1)
            assertTrue(sessions.exchangeMicrosoftToken("test", "tablet") is Outcome.Success)
            assertNull(workspaces.selectedWorkspaceId.value)
        }

    private suspend fun selectOriginal() {
        assertTrue(sessions.replaceSession(session(1)) is Outcome.Success)
        coEvery { api.workspace(11) } returns Workspace(11, "Original")
        assertTrue(workspaces.select(11) is Outcome.Success)
        assertEquals(11, workspaces.selectedWorkspaceId.value)
    }

    private fun page(items: List<Workspace>) {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("workspaces"))
        coEvery { api.workspacesPage(any()) } returns
            WorkspacePageWire(items, null, "v1", items.size, WorkspaceCountsWire(items.size, 0))
    }

    private fun session(accountId: Int) =
        AuthSession(
            accessToken = "test-access",
            accessTokenExpiresAt = InstantValue(Instant.now().plusSeconds(3_600)),
            refreshToken = "test-refresh",
            refreshTokenExpiresAt = InstantValue(Instant.now().plusSeconds(86_400)),
            user = AuthUser(accountId, "Tester", "test@example.com"),
        )
}
