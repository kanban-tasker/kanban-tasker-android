package com.johnsontech.kanbantasker.feature.integrations

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MicrosoftTodoCatalogChoicesTest {
    private val workspaces = mockk<WorkspaceCatalogRepository>()
    private val boards = mockk<BoardCatalogRepository>()
    private val owner = MutableStateFlow<CollectionOwner?>(CollectionOwner("local", 1, 1, 1))
    private val workspace = Workspace(80, "Remote workspace")
    private val board = Board(90, 80, name = "Remote board")
    private var state = MicrosoftTodoImportDestination()
    private val columnReads = mutableListOf<Triple<Int, Int, String?>>()

    init {
        every { workspaces.collectionOwner } returns owner
        every { boards.collectionOwner } returns owner
        coEvery { workspaces.metadata(80, expectedOwner = any()) } returns Outcome.Success(workspace)
        coEvery { boards.metadata(80, 90, expectedOwner = any()) } returns Outcome.Success(board)
        coEvery { workspaces.page(any(), expectedOwner = any()) } returns
            Outcome.Success(WorkspaceCatalogPage(CollectionPage(listOf(workspace), null, "v1", 1), 1, 0))
    }

    @Test fun `opening restores exact saved destination without enumerating catalogs`() =
        runTest {
            val choices = choices()
            runCurrent()
            choices.open(MicrosoftTodoImportDestinationDraft(80, 90, "Ready", Priority.HIGH), 1)
            assertEquals(workspace, state.selectedWorkspace)
            assertEquals(board, state.selectedBoard)
            assertEquals(Priority.HIGH, state.priority)
            assertEquals(listOf(Triple(80, 90, "Ready")), columnReads)
            coVerify(exactly = 0) { workspaces.page(any(), expectedOwner = any()) }
            coVerify(exactly = 0) { boards.page(any(), any(), any(), any(), any(), any()) }
        }

    @Test fun `workspace absent from startup is discoverable and selected without global mutation`() =
        runTest {
            val choices = choices()
            runCurrent()
            choices.open(null, null)
            runCurrent()
            assertEquals(listOf(workspace), state.workspaceChoices!!.items)
            choices.selectWorkspace(80)
            assertEquals(80, state.workspaceId)
            assertNull(state.selectedBoardId)
            assertNull(state.catalogPicker)
            assertTrue(columnReads.isEmpty())
        }

    @Test fun `late same-account replacement and dismissed choices cannot publish metadata`() =
        runTest {
            val delayed = CompletableDeferred<Outcome<Workspace>>()
            coEvery { workspaces.metadata(80, expectedOwner = any()) } coAnswers { delayed.await() }
            val choices = choices()
            runCurrent()
            val pending = async { choices.selectWorkspace(80) }
            runCurrent()
            owner.value = owner.value!!.copy(sessionGeneration = 2)
            delayed.complete(Outcome.Success(workspace))
            pending.await()
            runCurrent()
            assertNull(state.workspaceId)
            assertFalse(state.loadingBoards)
            val second = CompletableDeferred<Outcome<Workspace>>()
            coEvery { workspaces.metadata(80, expectedOwner = any()) } coAnswers { second.await() }
            val closed = async { choices.selectWorkspace(80) }
            runCurrent()
            choices.close()
            second.complete(Outcome.Success(workspace))
            closed.await()
            assertNull(state.workspaceId)
        }

    @Test fun `removed destination before import clears selection instead of permitting submission`() =
        runTest {
            val choices = choices()
            runCurrent()
            choices.open(MicrosoftTodoImportDestinationDraft(80, 90), null)
            state = state.copy(columns = listOf(KanbanColumn(100, 90, "Ready", 1)), selectedColumnName = "Ready")
            coEvery { boards.metadata(80, 90, expectedOwner = any()) } returns Outcome.Failure(AppError.NotFound())
            assertFalse(choices.validate())
            assertFalse(state.canImport)
            assertTrue(state.error is AppError.NotFound)
        }

    @Test fun `late validation after owner replacement cannot permit import`() =
        runTest {
            val choices = choices()
            runCurrent()
            choices.open(MicrosoftTodoImportDestinationDraft(80, 90), null)
            state = state.copy(columns = listOf(KanbanColumn(100, 90, "Ready", 1)), selectedColumnName = "Ready")
            val delayed = CompletableDeferred<Outcome<Workspace>>()
            coEvery { workspaces.metadata(80, expectedOwner = any()) } coAnswers { delayed.await() }
            val pending = async { choices.validate() }
            runCurrent()
            owner.value = owner.value!!.copy(sessionGeneration = 2)
            delayed.complete(Outcome.Success(workspace))
            assertFalse(pending.await())
        }

    @Test fun `workspace picker routes Next Previous Start without replacing saved off-window destination`() =
        runTest {
            coEvery { workspaces.page(any(), any()) } coAnswers {
                workspaceNavigationPage(firstArg())
            }
            val choices = choices()
            runCurrent()
            choices.open(MicrosoftTodoImportDestinationDraft(80, 90), null)
            choices.action(MicrosoftTodoCatalogAction.Open(MicrosoftTodoCatalogPicker.WORKSPACE))
            runCurrent()
            choices.action(MicrosoftTodoCatalogAction.More)
            runCurrent()
            assertEquals(100, state.workspaceChoices!!.items.size)
            val window = state.workspaceChoices!!
            choices.action(
                MicrosoftTodoCatalogAction.ObserveWorkspace(
                    com.johnsontech.kanbantasker.core.ui
                        .WorkspaceChoiceViewport(1010, 7, window.readerGeneration, window.publication),
                ),
            )
            choices.action(MicrosoftTodoCatalogAction.Retry)
            runCurrent()
            assertTrue(state.workspaceChoices!!.hasEarlier)
            choices.action(MicrosoftTodoCatalogAction.Earlier)
            runCurrent()
            assertEquals(
                1000,
                state.workspaceChoices!!
                    .items
                    .first()
                    .id,
            )
            choices.action(MicrosoftTodoCatalogAction.StartWorkspaces)
            runCurrent()
            assertEquals(50, state.workspaceChoices!!.items.size)
            assertEquals(workspace, state.selectedWorkspace)
            assertEquals(board, state.selectedBoard)
            coVerify(exactly = 2) {
                workspaces.page(
                    match { it.query == "" && it.cursor == null && it.anchorWorkspaceId == null && it.beforeWorkspaceId == 1010 },
                    any(),
                )
            }
        }

    private fun workspaceNavigationPage(query: WorkspaceCatalogQuery): Outcome<WorkspaceCatalogPage> {
        val anchor = query.anchorWorkspaceId
        val before = query.beforeWorkspaceId
        val start = (anchor ?: 1000) + if (query.cursor == null) 0 else 50
        val rows = if (before != null) (1000 until before).toList().takeLast(50) else (start until (start + 50).coerceAtMost(1100)).toList()
        val next = if (before == null && start + 50 < 1100) "next" else null
        return Outcome.Success(
            WorkspaceCatalogPage(
                CollectionPage(rows.map { Workspace(it, "Choice $it") }, next, "v1", 100),
                100,
                0,
                anchor != null || before != null,
            ),
        )
    }

    private fun TestScope.choices() =
        MicrosoftTodoCatalogChoices(workspaces, boards, backgroundScope, { state }, { state = it(state) }) { workspace, board, name ->
            columnReads += Triple(workspace, board, name)
        }

    @Test fun `queued retired board choice cannot replace exact restored scalar or fetch metadata`() =
        runTest {
            coEvery { boards.page(any(), any(), any(), any(), any(), any(), any()) } returns
                Outcome.Success(BoardCatalogPage(CollectionPage(listOf(BoardCatalogItem(90, 80, "Preview", "")), null, "v1", 1), 1, 0))
            val choices = choices()
            runCurrent()
            choices.open(MicrosoftTodoImportDestinationDraft(80, 90, "Ready"), null)
            choices.action(MicrosoftTodoCatalogAction.Open(MicrosoftTodoCatalogPicker.BOARD))
            runCurrent()
            val rendered = state.boardChoices
            choices.action(MicrosoftTodoCatalogAction.Search("new"))
            runCurrent()
            coEvery { boards.metadata(80, 90, expectedOwner = any()) } returns Outcome.Success(board.copy(name = "Wrong late replacement"))
            choices.selectBoard(90, expectedWindow = rendered)
            assertEquals(board, state.selectedBoard)
            assertEquals(listOf(Triple(80, 90, "Ready")), columnReads)
            coVerify(exactly = 1) { boards.metadata(80, 90, expectedOwner = any()) }
        }
}
