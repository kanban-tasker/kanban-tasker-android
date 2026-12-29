package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ConfirmedMutationRefreshFailureTest {
    @Test
    fun `selecting a new paged workspace hydrates its exact detail without enumerating the catalog`() =
        runTest {
            val fixture = Fixture()
            every { fixture.cache.observe(any(), CachedDocumentType.WORKSPACE, Workspace.serializer()) } returns flowOf(emptyList())
            coEvery { fixture.api.workspace(41) } returns Workspace(41, "Other client created this")
            assertTrue(fixture.workspaceRepository.select(41) is Outcome.Success)
            assertEquals(41, fixture.workspaceRepository.selectedWorkspaceId.value)
            coVerify(exactly = 1) { fixture.api.workspace(41) }
            coVerify(exactly = 0) { fixture.api.workspaces(any()) }
            coVerify(
                exactly = 0,
            ) { fixture.cache.replace(any(), CachedDocumentType.WORKSPACE, any<List<Workspace>>(), Workspace.serializer(), any()) }
        }

    @Test
    fun `failed uncached selection does not choose an unverified workspace`() =
        runTest {
            val fixture = Fixture()
            every { fixture.cache.observe(any(), CachedDocumentType.WORKSPACE, Workspace.serializer()) } returns flowOf(emptyList())
            coEvery { fixture.api.workspace(41) } throws refreshFailure()
            assertTrue(fixture.workspaceRepository.select(41) is Outcome.Failure)
            assertEquals(null, fixture.workspaceRepository.selectedWorkspaceId.value)
        }

    @Test
    fun `mismatched workspace detail cannot become the selected workspace`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.workspace(41) } returns Workspace(42, "Wrong resource")
            val result = fixture.workspaceRepository.select(41)
            assertTrue(result is Outcome.Failure)
            assertEquals(null, fixture.workspaceRepository.selectedWorkspaceId.value)
            coVerify(exactly = 0) { fixture.api.workspaces(any()) }
        }

    @Test
    fun `late exact workspace selection cannot replace a newer choice`() =
        runTest {
            val fixture = Fixture()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            every { fixture.cache.observe(any(), CachedDocumentType.WORKSPACE, Workspace.serializer()) } returns flowOf(emptyList())
            coEvery { fixture.api.workspace(41) } coAnswers {
                started.complete(Unit)
                release.await()
                Workspace(41, "Earlier choice")
            }
            coEvery { fixture.api.workspace(42) } returns Workspace(42, "Newer choice")
            val older = async { fixture.workspaceRepository.select(41) }
            started.await()
            assertTrue(fixture.workspaceRepository.select(42) is Outcome.Success)
            release.complete(Unit)
            assertTrue(older.await() is Outcome.Failure)
            assertEquals(42, fixture.workspaceRepository.selectedWorkspaceId.value)
        }

    @Test fun `denied exact selection preserves the previous verified workspace`() =
        runTest {
            val fixture = Fixture()
            every { fixture.cache.observe(any(), CachedDocumentType.WORKSPACE, Workspace.serializer()) } returns flowOf(emptyList())
            coEvery { fixture.api.workspace(41) } returns Workspace(41, "Current verified workspace")
            assertTrue(fixture.workspaceRepository.select(41) is Outcome.Success)
            coEvery { fixture.api.workspace(42) } throws
                retrofit2.HttpException(
                    retrofit2.Response.error<Unit>(403, "{}".toResponseBody()),
                )
            assertTrue(fixture.workspaceRepository.select(42) is Outcome.Failure)
            assertEquals(41, fixture.workspaceRepository.selectedWorkspaceId.value)
        }

    @Test
    fun `workspace creation does not enumerate and update stays successful when publication refresh fails`() =
        runTest {
            val fixture = Fixture()
            val createDraft = WorkspaceDraft(name = "Delivery")
            val updateDraft = WorkspaceDraft(name = "Delivery 2")
            val created = Workspace(id = 41, name = createDraft.name)
            val updated = created.copy(name = updateDraft.name)
            coEvery { fixture.api.createWorkspace(createDraft) } returns created
            coEvery { fixture.api.updateWorkspace(created.id, updateDraft) } returns updated
            coEvery { fixture.api.workspace(created.id) } throws refreshFailure()

            val createOutcome = fixture.workspaceRepository.create(createDraft)
            val updateOutcome = fixture.workspaceRepository.update(created.id, updateDraft)

            assertEquals(created, createOutcome.successValue())
            assertEquals(created.id, fixture.workspaceRepository.selectedWorkspaceId.value)
            assertEquals(updated, updateOutcome.successValue())
            coVerify(exactly = 1) { fixture.api.createWorkspace(createDraft) }
            coVerify(exactly = 1) { fixture.api.updateWorkspace(created.id, updateDraft) }
            coVerify(exactly = 1) { fixture.api.workspace(created.id) }
            coVerify(exactly = 0) { fixture.api.workspaces(any()) }
            coVerify(exactly = 1) { fixture.cache.put(any(), CachedDocumentType.WORKSPACE, created, Workspace.serializer(), "41") }
        }

    @Test fun `acknowledged workspace update survives denied current-context publication without replay`() =
        runTest {
            val fixture = Fixture()
            val original = Workspace(41, "Original")
            coEvery { fixture.api.workspace(41) } returns original
            assertTrue(fixture.workspaceRepository.select(41) is Outcome.Success)
            val draft = WorkspaceDraft("Updated")
            val updated = original.copy(name = draft.name)
            coEvery { fixture.api.updateWorkspace(41, draft) } returns updated
            coEvery { fixture.api.workspace(41) } throws retrofit2.HttpException(retrofit2.Response.error<Unit>(403, "{}".toResponseBody()))
            assertEquals(updated, fixture.workspaceRepository.update(41, draft).successValue())
            assertEquals(null, fixture.workspaceRepository.selectedWorkspaceId.value)
            coVerify(exactly = 1) { fixture.api.updateWorkspace(41, draft) }
            coVerify(exactly = 0) { fixture.api.workspaces(any()) }
        }

    @Test
    fun `board create and update return acknowledged records without catalog publication reads`() =
        runTest {
            val fixture = Fixture()
            val created = Board(id = 42, workspaceId = WORKSPACE_ID, name = "Roadmap")
            val updated = created.copy(name = "Roadmap 2")
            coEvery { fixture.api.createBoard(WORKSPACE_ID, any()) } returns created
            coEvery { fixture.api.updateBoard(WORKSPACE_ID, created.id, updated) } returns updated
            coEvery { fixture.api.boardCatalogPage(WORKSPACE_ID, "", null, "all", 100, includeMetadata = true) } throws refreshFailure()

            val createOutcome = fixture.boardRepository.createBoard(WORKSPACE_ID, created.name, null)
            val updateOutcome = fixture.boardRepository.updateBoard(WORKSPACE_ID, updated)

            assertEquals(created, createOutcome.successValue())
            assertEquals(updated, updateOutcome.successValue())
            coVerify(exactly = 1) { fixture.api.createBoard(WORKSPACE_ID, any()) }
            coVerify(exactly = 1) { fixture.api.updateBoard(WORKSPACE_ID, created.id, updated) }
            coVerify(exactly = 0) { fixture.api.boardCatalogPage(WORKSPACE_ID, "", null, "all", 100, includeMetadata = true) }
            io.mockk.confirmVerified(fixture.api)
        }

    @Test fun `board archive uses one write no catalog and rejects unsuccessful responses`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.deleteBoard(WORKSPACE_ID, BOARD_ID) } returns retrofit2.Response.success(Unit)
            assertEquals(Outcome.Success(Unit), fixture.boardRepository.archiveBoard(WORKSPACE_ID, BOARD_ID))
            coVerify(exactly = 1) { fixture.api.deleteBoard(WORKSPACE_ID, BOARD_ID) }
            io.mockk.confirmVerified(fixture.api)
            io.mockk.clearMocks(fixture.api, answers = false, recordedCalls = true)
            coEvery { fixture.api.deleteBoard(WORKSPACE_ID, BOARD_ID) } returns retrofit2.Response.error(403, "{}".toResponseBody())
            assertTrue(fixture.boardRepository.archiveBoard(WORKSPACE_ID, BOARD_ID) is Outcome.Failure)
            coVerify(exactly = 1) { fixture.api.deleteBoard(WORKSPACE_ID, BOARD_ID) }
            io.mockk.confirmVerified(fixture.api)
        }

    @Test fun `guarded column repository fences expected owner before issuing a command`() =
        runTest {
            val fixture = Fixture()
            val columns = DefaultBoardColumnMutationRepository(fixture.api, fixture.support)
            val owner =
                com.johnsontech.kanbantasker.core.model
                    .CollectionOwner("development", ACCOUNT_ID, 1, 1)
            val column =
                com.johnsontech.kanbantasker.core.model
                    .KanbanColumn(4, BOARD_ID, "Review", 2)
            val intent =
                com.johnsontech.kanbantasker.core.model.BoardColumnMutation
                    .Write(column, "100")
            assertTrue(columns.mutate(WORKSPACE_ID, intent, owner.copy(sessionGeneration = 2)) is Outcome.Failure)
            coVerify(exactly = 0) { fixture.api.writeBoardColumn(any(), any(), any()) }
            coEvery { fixture.api.writeBoardColumn(WORKSPACE_ID, BOARD_ID, any()) } returns
                com.johnsontech.kanbantasker.core.network
                    .BoardColumnMutationWire(column, "101")
            assertEquals(column, columns.mutate(WORKSPACE_ID, intent, owner).successValue().column)
            coVerify(exactly = 1) { fixture.api.writeBoardColumn(WORKSPACE_ID, BOARD_ID, any()) }
            io.mockk.confirmVerified(fixture.api)
        }

    @Test
    fun `task create and update return confirmed receipts without publication refresh`() =
        runTest {
            val fixture = Fixture()
            val createDraft = TaskDraft(boardId = BOARD_ID, title = "Ship", category = "Open")
            val updateDraft = createDraft.copy(id = 43, title = "Ship safely")
            val created = KanbanTask(id = 43, boardId = BOARD_ID, title = createDraft.title, category = createDraft.category)
            val updated = created.copy(title = updateDraft.title)
            coEvery { fixture.api.createTask(WORKSPACE_ID, createDraft) } returns created
            coEvery { fixture.api.task(WORKSPACE_ID, created.id) } returns created
            coEvery { fixture.api.updateTask(WORKSPACE_ID, created.id, updateDraft) } returns updated
            coEvery { fixture.api.boardCatalogPage(WORKSPACE_ID, "", null, "all", 100, includeMetadata = true) } throws refreshFailure()

            val createOutcome = fixture.boardRepository.saveTask(WORKSPACE_ID, createDraft)
            val updateOutcome = fixture.boardRepository.saveTask(WORKSPACE_ID, updateDraft)

            assertEquals(created, createOutcome.successValue())
            assertEquals(updated, updateOutcome.successValue())
            coVerify(exactly = 1) { fixture.api.createTask(WORKSPACE_ID, createDraft) }
            coVerify(exactly = 1) { fixture.api.updateTask(WORKSPACE_ID, created.id, updateDraft) }
            coVerify(exactly = 0) { fixture.api.boardCatalogPage(WORKSPACE_ID, "", null, "all", 100, includeMetadata = true) }
            coVerify(exactly = 0) { fixture.api.task(WORKSPACE_ID, created.id) }
        }

    @Test
    fun `list create and update stay successful when publication refresh fails`() =
        runTest {
            val fixture = Fixture()
            val createDraft = TaskListDraft(name = "Launch")
            val updateDraft = createDraft.copy(id = 44, name = "Launch 2")
            val created = TaskList(id = 44, workspaceId = WORKSPACE_ID, name = createDraft.name)
            val updated = created.copy(name = updateDraft.name)
            coEvery { fixture.api.createList(WORKSPACE_ID, createDraft) } returns created
            coEvery { fixture.api.updateList(WORKSPACE_ID, created.id, updateDraft) } returns updated
            coEvery { fixture.api.listCatalogPage(WORKSPACE_ID, "", null, 100, null, "all", true) } throws refreshFailure()

            val createOutcome = fixture.listsRepository.saveList(WORKSPACE_ID, createDraft)
            val updateOutcome = fixture.listsRepository.saveList(WORKSPACE_ID, updateDraft)

            assertEquals(created, createOutcome.successValue())
            assertEquals(updated, updateOutcome.successValue())
            coVerify(exactly = 1) { fixture.api.createList(WORKSPACE_ID, createDraft) }
            coVerify(exactly = 1) { fixture.api.updateList(WORKSPACE_ID, created.id, updateDraft) }
            coVerify(exactly = 2) { fixture.api.listCatalogPage(WORKSPACE_ID, "", null, 100, null, "all", true) }
        }

    @Test
    fun `list item create and update stay successful when publication refresh fails`() =
        runTest {
            val fixture = Fixture()
            val createDraft = TaskListItemDraft(listId = LIST_ID, title = "Prepare release")
            val updateDraft = createDraft.copy(id = 45, title = "Prepare safe release")
            val created = TaskListItem(id = 45, listId = LIST_ID, title = createDraft.title)
            val updated = created.copy(title = updateDraft.title)
            coEvery { fixture.api.createListItem(WORKSPACE_ID, LIST_ID, createDraft) } returns created
            coEvery { fixture.api.updateListItem(WORKSPACE_ID, LIST_ID, created.id, updateDraft) } returns updated
            coEvery { fixture.api.listCatalogPage(WORKSPACE_ID, "", null, 100, null, "all", true) } throws refreshFailure()

            val createOutcome = fixture.listsRepository.saveItem(WORKSPACE_ID, createDraft)
            val updateOutcome = fixture.listsRepository.saveItem(WORKSPACE_ID, updateDraft)

            assertEquals(created, createOutcome.successValue())
            assertEquals(updated, updateOutcome.successValue())
            coVerify(exactly = 1) { fixture.api.createListItem(WORKSPACE_ID, LIST_ID, createDraft) }
            coVerify(exactly = 1) { fixture.api.updateListItem(WORKSPACE_ID, LIST_ID, created.id, updateDraft) }
            coVerify(exactly = 2) { fixture.api.listCatalogPage(WORKSPACE_ID, "", null, 100, null, "all", true) }
        }

    private class Fixture {
        private val sessionState =
            MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(ACCOUNT_ID, "Tester", "tester@example.com")))
        private val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
        private val session =
            mockk<SessionRepository> {
                every { state } returns sessionState
                every { generation } returns 1L
            }
        private val access =
            mockk<AccessRepository> {
                every { state } returns accessState
                every { generation } returns 1L
            }
        val api = mockk<KanbanApiService>()
        val cache = mockk<DocumentCache>(relaxed = true)
        val support = RepositorySupport(session, access, environment(), NetworkErrorMapper())
        private val boardContext = BoardDataContext(access, session, cache, api, support)
        val workspaceRepository = DefaultWorkspaceRepository(session, access, cache, api, support, SessionWorkspaceSelection())
        val boardRepository = DefaultBoardRepository(boardContext)
        val listsRepository = DefaultListsRepository(access, session, cache, api, support)
    }

    private companion object {
        const val ACCOUNT_ID = 7
        const val WORKSPACE_ID = 9
        const val BOARD_ID = 12
        const val LIST_ID = 15

        fun refreshFailure() = IOException("authoritative refresh failed")

        fun environment() =
            EnvironmentConfig(
                name = "development",
                apiBaseUrl = "http://10.0.2.2:5002/",
                webBaseUrl = "http://10.0.2.2:5173/",
                applicationId = "test",
                versionName = "test",
                playBillingEnabled = false,
            )
    }
}

private fun <T> Outcome<T>.successValue(): T {
    assertTrue(this is Outcome.Success)
    return (this as Outcome.Success).value
}
