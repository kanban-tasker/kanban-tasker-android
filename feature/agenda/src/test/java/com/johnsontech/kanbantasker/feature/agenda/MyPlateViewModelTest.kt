package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.Workspace
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MyPlateViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val agendaRepository = mockk<AgendaRepository>()
    private val workspaceRepository = mockk<WorkspaceRepository>()
    private val boardRepository = mockk<BoardRepository>()
    private val selectedWorkspaceId = MutableStateFlow<Int?>(WORKSPACE_ONE)
    private val workspaces = MutableStateFlow(listOf(workspace(WORKSPACE_ONE), workspace(WORKSPACE_TWO)))

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { workspaceRepository.selectedWorkspaceId } returns selectedWorkspaceId
        every { workspaceRepository.workspaces } returns workspaces
        coEvery { workspaceRepository.select(any()) } coAnswers {
            selectedWorkspaceId.value = firstArg()
            Outcome.Success(Unit)
        }
        coEvery { agendaRepository.myPlate(any()) } returns Outcome.Success(agenda("Loaded"))
        coEvery { boardRepository.refresh(any()) } coAnswers {
            val workspaceId = firstArg<Int>()
            Outcome.Success(listOf(board(BOARD_ONE + workspaceId, workspaceId)))
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `search board and priority project locally while archive changes authoritative query`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.setQuery("loaded")
            viewModel.openFilters()
            viewModel.setDraftPriority(MyPlatePriorityFilter.LOW)
            viewModel.setDraftBoard(MyPlateBoardIdentity(WORKSPACE_ONE, BOARD_ONE))
            viewModel.applyFilters()
            advanceUntilIdle()

            coVerify(exactly = 1) { agendaRepository.myPlate(any()) }
            viewModel.openFilters()
            viewModel.setDraftIncludeArchived(true)
            viewModel.applyFilters()
            advanceUntilIdle()

            coVerify(exactly = 1) {
                agendaRepository.myPlate(
                    match {
                        it.scope == AgendaScope.CURRENT &&
                            it.workspaceId == WORKSPACE_ONE &&
                            it.includeArchived &&
                            it.query == null &&
                            it.priority == null
                    },
                )
            }
        }

    @Test
    fun `pull refresh retains content and publishes typed loaded error`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()
            val replacement = CompletableDeferred<Outcome<MyPlateAgenda>>()
            coEvery { agendaRepository.myPlate(any()) } coAnswers { replacement.await() }

            viewModel.refresh()
            runCurrent()

            assertEquals(
                "Loaded",
                viewModel.state.value.agenda
                    ?.tasks
                    ?.single()
                    ?.title,
            )
            assertTrue(viewModel.state.value.refreshing)
            val failure = AppError.Network("Offline")
            replacement.complete(Outcome.Failure(failure))
            advanceUntilIdle()

            assertEquals(
                "Loaded",
                viewModel.state.value.agenda
                    ?.tasks
                    ?.single()
                    ?.title,
            )
            assertEquals(failure, viewModel.state.value.error)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `all workspaces keeps global selection and workspace choice returns to current scope`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.selectAllWorkspaces()
            advanceUntilIdle()

            assertEquals(MyPlateWorkspaceScope.ALL, viewModel.state.value.scope)
            assertEquals(WORKSPACE_ONE, selectedWorkspaceId.value)
            coVerify { agendaRepository.myPlate(match { it.scope == AgendaScope.ALL }) }
            viewModel.openWorkspaceSelector()
            viewModel.selectWorkspace(WORKSPACE_TWO)
            advanceUntilIdle()

            assertEquals(WORKSPACE_TWO, selectedWorkspaceId.value)
            assertEquals(MyPlateWorkspaceScope.CURRENT, viewModel.state.value.scope)
            assertFalse(viewModel.state.value.workspaceSelectorVisible)
            coVerify(exactly = 1) { workspaceRepository.select(WORKSPACE_TWO) }
        }

    @Test
    fun `workspace denial remains typed and retry repeats the selection`() =
        runTest(dispatcher) {
            val denial = AppError.FeatureDenied("Upgrade required", "workspace_access", "required")
            var attempts = 0
            coEvery { workspaceRepository.select(WORKSPACE_TWO) } coAnswers {
                attempts += 1
                if (attempts == 1) {
                    Outcome.Failure(denial)
                } else {
                    selectedWorkspaceId.value = WORKSPACE_TWO
                    Outcome.Success(Unit)
                }
            }
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.openWorkspaceSelector()
            viewModel.selectWorkspace(WORKSPACE_TWO)
            advanceUntilIdle()

            assertEquals(denial, viewModel.state.value.error)
            assertEquals(WORKSPACE_TWO, viewModel.state.value.failedWorkspaceSelectionId)
            viewModel.retryWorkspaceSelection()
            advanceUntilIdle()

            assertEquals(2, attempts)
            assertEquals(WORKSPACE_TWO, selectedWorkspaceId.value)
            assertEquals(null, viewModel.state.value.error)
        }

    @Test
    fun `older refresh cannot replace a newer response`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()
            val older = CompletableDeferred<Outcome<MyPlateAgenda>>()
            val newer = CompletableDeferred<Outcome<MyPlateAgenda>>()
            var request = 0
            coEvery { agendaRepository.myPlate(any()) } coAnswers {
                request += 1
                withContext(NonCancellable) { if (request == 1) older.await() else newer.await() }
            }

            viewModel.refresh()
            runCurrent()
            viewModel.refresh()
            runCurrent()
            newer.complete(Outcome.Success(agenda("Newer")))
            advanceUntilIdle()
            older.complete(Outcome.Success(agenda("Older")))
            advanceUntilIdle()

            assertEquals(
                "Newer",
                viewModel.state.value.agenda
                    ?.tasks
                    ?.single()
                    ?.title,
            )
        }

    @Test
    fun `filter draft is discarded on dismiss and committed exactly on Done`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.openFilters()
            viewModel.setDraftPriority(MyPlatePriorityFilter.NONE)
            viewModel.dismissFilters()
            assertEquals(MyPlatePriorityFilter.ANY, viewModel.state.value.filters.priority)
            assertEquals(null, viewModel.state.value.filterDraft)

            viewModel.openFilters()
            viewModel.setDraftPriority(MyPlatePriorityFilter.NONE)
            viewModel.applyFilters()
            assertEquals(MyPlatePriorityFilter.NONE, viewModel.state.value.filters.priority)
            assertEquals(null, viewModel.state.value.filterDraft)
        }

    @Test
    fun `quick task opens the only current workspace board directly`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.requestQuickTask()
            advanceUntilIdle()

            assertEquals(
                MyPlateNavigationIntent.OpenTaskEditor(WORKSPACE_ONE, BOARD_ONE + WORKSPACE_ONE),
                viewModel.state.value.navigationIntent,
            )
            assertEquals(AgendaQuickTaskPicker.NONE, viewModel.state.value.quickTask.picker)
            coVerify(exactly = 1) { boardRepository.refresh(WORKSPACE_ONE) }
        }

    @Test
    fun `all workspace quick task requires explicit workspace and board choices`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.selectAllWorkspaces()
            advanceUntilIdle()

            viewModel.requestQuickTask()

            assertEquals(AgendaQuickTaskPicker.WORKSPACE, viewModel.state.value.quickTask.picker)
            assertEquals(null, viewModel.state.value.navigationIntent)
            viewModel.selectQuickTaskWorkspace(WORKSPACE_TWO)
            advanceUntilIdle()

            assertEquals(AgendaQuickTaskPicker.BOARD, viewModel.state.value.quickTask.picker)
            assertEquals(
                listOf(BOARD_ONE + WORKSPACE_TWO),
                viewModel.state.value.quickTask.boards
                    .map(Board::id),
            )
            assertEquals(null, viewModel.state.value.navigationIntent)
            viewModel.selectQuickTaskBoard(BOARD_ONE + WORKSPACE_TWO)

            assertEquals(
                MyPlateNavigationIntent.OpenTaskEditor(WORKSPACE_TWO, BOARD_ONE + WORKSPACE_TWO),
                viewModel.state.value.navigationIntent,
            )
            assertEquals(WORKSPACE_ONE, selectedWorkspaceId.value)
        }

    @Test
    fun `no eligible board routes to Boards only after confirmation`() =
        runTest(dispatcher) {
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns Outcome.Success(emptyList())
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.requestQuickTask()
            advanceUntilIdle()

            assertEquals(
                WORKSPACE_ONE,
                viewModel.state.value.boardRequirement
                    ?.workspaceId,
            )
            assertEquals(null, viewModel.state.value.navigationIntent)
            viewModel.confirmOpenBoards()

            assertTrue(viewModel.state.value.navigationIntent is MyPlateNavigationIntent.OpenBoards)
            assertEquals(null, viewModel.state.value.boardRequirement)
        }

    @Test
    fun `dismissed quick task ignores a delayed board response`() =
        runTest(dispatcher) {
            val response = CompletableDeferred<Outcome<List<Board>>>()
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } coAnswers {
                withContext(NonCancellable) { response.await() }
            }
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.requestQuickTask()
            runCurrent()
            assertEquals(AgendaQuickTaskPicker.BOARD, viewModel.state.value.quickTask.picker)
            viewModel.dismissQuickTask()
            response.complete(Outcome.Success(listOf(board(BOARD_ONE, WORKSPACE_ONE))))
            advanceUntilIdle()

            assertEquals(AgendaQuickTaskPicker.NONE, viewModel.state.value.quickTask.picker)
            assertEquals(null, viewModel.state.value.navigationIntent)
        }

    private fun viewModel() = MyPlateViewModel(agendaRepository, workspaceRepository, boardRepository)

    private fun agenda(title: String) =
        MyPlateAgenda(
            tasks =
                listOf(
                    KanbanTask(
                        id = 1,
                        workspaceId = WORKSPACE_ONE,
                        boardId = BOARD_ONE,
                        title = title,
                        category = "Open",
                        priority = "Low",
                    ),
                ),
            boards = listOf(Board(BOARD_ONE, WORKSPACE_ONE, "Workspace 1", "Board 1")),
        )

    private companion object {
        const val WORKSPACE_ONE = 1
        const val WORKSPACE_TWO = 2
        const val BOARD_ONE = 11

        fun workspace(id: Int) = Workspace(id = id, name = "Workspace $id")

        fun board(
            id: Int,
            workspaceId: Int,
        ) = Board(id = id, workspaceId = workspaceId, name = "Board $id")
    }
}
