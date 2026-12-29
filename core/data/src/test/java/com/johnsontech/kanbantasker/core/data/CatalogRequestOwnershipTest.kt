package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceArchiveFilter
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import com.johnsontech.kanbantasker.core.network.BoardColumnCountsWire
import com.johnsontech.kanbantasker.core.network.BoardColumnSummaryPageWire
import com.johnsontech.kanbantasker.core.network.BoardTaskSummaryWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.WorkspacePageWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class CatalogRequestOwnershipTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val session = mockk<SessionRepository>()
    private val access = mockk<AccessRepository>()
    private val source = mockk<WorkspaceCatalogRepository>()
    private val api = mockk<KanbanApiService>()
    private val environment = EnvironmentConfig("development", "http://localhost/", "http://localhost/", "test", "test", false)
    private val support = RepositorySupport(session, access, environment, NetworkErrorMapper())
    private val boards: DefaultBoardCatalogRepository
    private val columns: DefaultColumnCatalogRepository
    private val tasks: DefaultBoardTaskPageRepository
    private val countedColumns: DefaultBoardColumnPageRepository
    private val workspaces: DefaultWorkspaceCatalogRepository

    init {
        every { source.collectionOwner } returns MutableStateFlow(owner)
        every { session.state } returns MutableStateFlow(SessionState.Authenticated(AuthUser(7, "Tester", "test@example.com")))
        every { session.generation } returns owner.sessionGeneration
        every { access.state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
        every { access.generation } returns owner.accessGeneration
        workspaces = DefaultWorkspaceCatalogRepository(session, access, api, support)
        boards = DefaultBoardCatalogRepository(source, api, support)
        columns = DefaultColumnCatalogRepository(source, api, support)
        tasks = DefaultBoardTaskPageRepository(source, api, support)
        countedColumns = DefaultBoardColumnPageRepository(source, api, support)
    }

    @Test fun `captured catalog reads never dispatch under replacement account or authority`() =
        runTest {
            listOf(
                owner.copy(accountId = 8),
                owner.copy(sessionGeneration = 1),
                owner.copy(accessGeneration = 2),
                owner.copy(environment = "staging"),
            ).forEach { old ->
                assertTrue(
                    workspaces.page(
                        WorkspaceCatalogQuery("private query"),
                        expectedOwner = old,
                    ) is Outcome.Failure,
                )
                assertTrue(workspaces.metadata(1, old) is Outcome.Failure)
                assertTrue(boards.page(1, "private query", null, expectedOwner = old) is Outcome.Failure)
                assertTrue(boards.metadata(1, 2, old) is Outcome.Failure)
                assertTrue(columns.page(1, 2, "private query", null, old) is Outcome.Failure)
                assertTrue(columns.detail(1, 2, 3, old) is Outcome.Failure)
                assertTrue(columns.named(1, 2, "Private column", old) is Outcome.Failure)
                assertTrue(tasks.page(1, BoardTaskPageQuery(2, 3), old) is Outcome.Failure)
                assertTrue(countedColumns.page(1, 2, BoardColumnPageQuery(), old) is Outcome.Failure)
            }
            coVerify(exactly = 0) { api.pagingCapabilities() }
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any(), any(), true) }
            coVerify(exactly = 0) { api.columns(any(), any()) }
            coVerify(exactly = 0) { api.workspaces(any()) }
            coVerify(exactly = 0) { api.workspace(any()) }
            coVerify(exactly = 0) { api.boardTaskSummaryPage(any(), any()) }
            coVerify(exactly = 0) { api.boardColumnSummaryPage(any(), any(), any()) }
        }

    @Test fun `workspace query preserves search archive continuation and directional seek under captured owner`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("workspaces", "workspace-anchors", "workspace-before-anchors"))
            val queries =
                listOf(
                    WorkspaceCatalogQuery(" match ", WorkspaceArchiveFilter.ARCHIVED, "next", anchorWorkspaceId = 75),
                    WorkspaceCatalogQuery(" match ", WorkspaceArchiveFilter.ACTIVE, "next", beforeWorkspaceId = 75),
                )
            queries.forEach { query ->
                val parameters =
                    mapOf("query" to "match", "archive" to query.archive.wireValue, "cursor" to "next", "pageSize" to "50") +
                        if (query.anchorWorkspaceId != null) {
                            mapOf("anchorWorkspaceId" to query.anchorWorkspaceId.toString())
                        } else {
                            mapOf("beforeWorkspaceId" to query.beforeWorkspaceId.toString())
                        }
                coEvery { api.workspacesPage(parameters) } returns
                    WorkspacePageWire(listOf(Workspace(75, "Match")), null, "revision", isAnchoredWindow = true)
                assertTrue(workspaces.page(query, owner) is Outcome.Success)
                coVerify(exactly = 1) { api.workspacesPage(parameters) }
            }
            coVerify(exactly = 0) { api.workspaces(any()) }
        }

    @Test fun `current owner rejects absent board and column contracts without enumeration`() =
        runTest {
            coEvery { api.pagingCapabilities() } throws HttpException(Response.error<Any>(404, "{}".toResponseBody()))
            assertTrue(boards.page(1, "", null, expectedOwner = owner) is Outcome.Failure)
            assertTrue(boards.metadata(1, 2, owner) is Outcome.Failure)
            assertTrue(columns.page(1, 2, "", null, owner) is Outcome.Failure)
            assertTrue(columns.detail(1, 2, 3, owner) is Outcome.Failure)
            assertTrue(columns.named(1, 2, "Column", owner) is Outcome.Failure)
            assertTrue(countedColumns.page(1, 2, BoardColumnPageQuery(), owner) is Outcome.Failure)
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any(), any(), true) }
            coVerify(exactly = 0) { api.columns(any(), any()) }
            coVerify(exactly = 0) { api.boardColumnSummaryPage(any(), any(), any()) }
        }

    @Test fun `counted column preparation cannot be reused after authority generation replacement`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(
                    1,
                    50,
                    100,
                    listOf(
                        "effective-board-columns",
                        "effective-column-before-anchors",
                        "task-effective-columns",
                        "task-effective-column-move",
                    ),
                )
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns
                BoardColumnSummaryPageWire(
                    emptyList(),
                    null,
                    "revision",
                    0,
                    boardColumnCounts = BoardColumnCountsWire(0),
                )
            repeat(4) { assertTrue(countedColumns.page(1, 2, BoardColumnPageQuery(), owner) is Outcome.Success) }
            coVerify(exactly = 1) { api.pagingCapabilities() }
            every { access.generation } returns owner.accessGeneration + 1
            assertTrue(countedColumns.page(1, 2, BoardColumnPageQuery(), owner) is Outcome.Failure)
            assertTrue(
                countedColumns.page(
                    1,
                    2,
                    BoardColumnPageQuery(),
                    owner.copy(accessGeneration = owner.accessGeneration + 1),
                ) is Outcome.Success,
            )
            coVerify(exactly = 2) { api.pagingCapabilities() }
            coVerify(exactly = 5) { api.boardColumnSummaryPage(1, 2, any()) }
        }

    @Test fun `summary preparation is reused only within the same exact owner generation`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("tasks", "task-effective-columns", "task-before-anchors"))
            coEvery { api.boardTaskSummaryPage(1, any()) } returns
                CollectionPageWire<BoardTaskSummaryWire>(emptyList(), null, "revision", 0)
            repeat(4) { assertTrue(tasks.page(1, BoardTaskPageQuery(2, 3), owner) is Outcome.Success) }
            coVerify(exactly = 1) { api.pagingCapabilities() }
            every { session.generation } returns owner.sessionGeneration + 1
            assertTrue(tasks.page(1, BoardTaskPageQuery(2, 3), owner) is Outcome.Failure)
            assertTrue(
                tasks.page(1, BoardTaskPageQuery(2, 3), owner.copy(sessionGeneration = owner.sessionGeneration + 1)) is Outcome.Success,
            )
            coVerify(exactly = 2) { api.pagingCapabilities() }
            coVerify(exactly = 5) { api.boardTaskSummaryPage(1, any()) }
        }
}
