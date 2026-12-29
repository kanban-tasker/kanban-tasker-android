package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayAgenda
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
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
        coEvery { agendaRepository.today(any()) } returns Outcome.Success(TodayAgenda())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `All workspaces changes agenda scope without changing global selection`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.selectAllWorkspaces()
            advanceUntilIdle()

            assertEquals(TodayWorkspaceScope.ALL, viewModel.state.value.scope)
            assertEquals(WORKSPACE_ONE, selectedWorkspaceId.value)
            coVerify(exactly = 0) { workspaceRepository.select(any()) }
            coVerify { agendaRepository.today(match { it.scope == AgendaScope.ALL && it.workspaceId == WORKSPACE_ONE }) }
        }

    @Test
    fun `choosing a workspace updates global selection and returns to current scope`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.selectAllWorkspaces()
            advanceUntilIdle()

            viewModel.openWorkspaceSelector()
            viewModel.selectWorkspace(WORKSPACE_TWO)
            advanceUntilIdle()

            assertEquals(WORKSPACE_TWO, selectedWorkspaceId.value)
            assertEquals(TodayWorkspaceScope.CURRENT, viewModel.state.value.scope)
            assertFalse(viewModel.state.value.workspaceSelectorVisible)
            coVerify(exactly = 1) { workspaceRepository.select(WORKSPACE_TWO) }
            coVerify { agendaRepository.today(match { it.scope == AgendaScope.CURRENT && it.workspaceId == WORKSPACE_TWO }) }
        }

    @Test
    fun `pull refresh retains loaded content while replacement is pending`() =
        runTest(dispatcher) {
            coEvery { agendaRepository.today(any()) } returns
                Outcome.Success(TodayAgenda(dueToday = listOf(task("Loaded"))))
            val viewModel = viewModel()
            advanceUntilIdle()
            val replacement = CompletableDeferred<Outcome<TodayAgenda>>()
            coEvery { agendaRepository.today(any()) } coAnswers { replacement.await() }

            viewModel.refresh()
            runCurrent()

            assertEquals(
                "Loaded",
                viewModel.state.value.agenda
                    ?.dueToday
                    ?.single()
                    ?.title,
            )
            assertTrue(viewModel.state.value.refreshing)
            replacement.complete(Outcome.Success(TodayAgenda(dueToday = listOf(task("Fresh")))))
            advanceUntilIdle()
            assertEquals(
                "Fresh",
                viewModel.state.value.agenda
                    ?.dueToday
                    ?.single()
                    ?.title,
            )
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `older refresh cannot replace a newer Today response`() =
        runTest(dispatcher) {
            val viewModel = viewModel()
            advanceUntilIdle()
            val older = CompletableDeferred<Outcome<TodayAgenda>>()
            val newer = CompletableDeferred<Outcome<TodayAgenda>>()
            var request = 0
            coEvery { agendaRepository.today(any()) } coAnswers {
                request += 1
                withContext(NonCancellable) { if (request == 1) older.await() else newer.await() }
            }

            viewModel.refresh()
            runCurrent()
            viewModel.refresh()
            runCurrent()
            newer.complete(Outcome.Success(TodayAgenda(dueToday = listOf(task("Newer")))))
            advanceUntilIdle()
            older.complete(Outcome.Success(TodayAgenda(dueToday = listOf(task("Older")))))
            advanceUntilIdle()

            assertEquals(
                "Newer",
                viewModel.state.value.agenda
                    ?.dueToday
                    ?.single()
                    ?.title,
            )
        }

    @Test
    fun `All workspaces invalidates a pending global workspace selection`() =
        runTest(dispatcher) {
            val selection = CompletableDeferred<Outcome<Unit>>()
            coEvery { workspaceRepository.select(WORKSPACE_TWO) } coAnswers {
                withContext(NonCancellable) { selection.await() }
            }
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.openWorkspaceSelector()
            viewModel.selectWorkspace(WORKSPACE_TWO)
            runCurrent()
            viewModel.selectAllWorkspaces()
            selection.complete(Outcome.Success(Unit))
            advanceUntilIdle()

            assertEquals(TodayWorkspaceScope.ALL, viewModel.state.value.scope)
            assertEquals(WORKSPACE_ONE, viewModel.state.value.selectedWorkspaceId)
            assertFalse(viewModel.state.value.selectingWorkspace)
        }

    @Test
    fun `workspace denial remains typed and retry selects the same workspace`() =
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
    fun `one board in current scope emits editor intent`() =
        runTest(dispatcher) {
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns Outcome.Success(listOf(board(11, WORKSPACE_ONE)))
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.requestQuickTask()
            advanceUntilIdle()

            assertEquals(
                TodayNavigationIntent.OpenTaskEditor(WORKSPACE_ONE, 11),
                viewModel.state.value.navigationIntent,
            )
            viewModel.consumeNavigation()
            assertEquals(null, viewModel.state.value.navigationIntent)
        }

    @Test
    fun `multiple current boards require an explicit board choice`() =
        runTest(dispatcher) {
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns
                Outcome.Success(listOf(board(11, WORKSPACE_ONE), board(12, WORKSPACE_ONE)))
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.requestQuickTask()
            advanceUntilIdle()

            assertEquals(TodayQuickTaskPicker.BOARD, viewModel.state.value.quickTask.picker)
            assertEquals(null, viewModel.state.value.navigationIntent)
            viewModel.selectQuickTaskBoard(12)
            assertEquals(
                TodayNavigationIntent.OpenTaskEditor(WORKSPACE_ONE, 12),
                viewModel.state.value.navigationIntent,
            )
        }

    @Test
    fun `all scope asks for workspace before loading only that workspace boards`() =
        runTest(dispatcher) {
            coEvery { boardRepository.refresh(WORKSPACE_TWO) } returns Outcome.Success(listOf(board(22, WORKSPACE_TWO)))
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.selectAllWorkspaces()
            advanceUntilIdle()

            viewModel.requestQuickTask()
            runCurrent()

            assertEquals(TodayQuickTaskPicker.WORKSPACE, viewModel.state.value.quickTask.picker)
            coVerify(exactly = 0) { boardRepository.refresh(any()) }
            viewModel.selectQuickTaskWorkspace(WORKSPACE_TWO)
            advanceUntilIdle()

            coVerify(exactly = 1) { boardRepository.refresh(WORKSPACE_TWO) }
            coVerify(exactly = 0) { boardRepository.refresh(WORKSPACE_ONE) }
            assertEquals(TodayQuickTaskPicker.BOARD, viewModel.state.value.quickTask.picker)
            assertEquals(
                listOf(22),
                viewModel.state.value.quickTask.boards
                    .map(Board::id),
            )
            assertEquals(null, viewModel.state.value.navigationIntent)
        }

    @Test
    fun `no board explains requirement before routing to Boards`() =
        runTest(dispatcher) {
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns Outcome.Success(emptyList())
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.requestQuickTask()
            advanceUntilIdle()

            val requirement = viewModel.state.value.boardRequirement
            assertNotNull(requirement)
            assertTrue(requirement?.message.orEmpty().contains("board", ignoreCase = true))
            assertEquals(null, viewModel.state.value.navigationIntent)
            viewModel.confirmOpenBoards()
            assertEquals(
                TodayNavigationIntent.OpenBoards(WORKSPACE_ONE, requirement?.message.orEmpty()),
                viewModel.state.value.navigationIntent,
            )
        }

    private fun viewModel() = TodayViewModel(agendaRepository, workspaceRepository, boardRepository)

    private fun task(title: String) =
        KanbanTask(
            id = 5,
            boardId = 11,
            title = title,
            category = "To Do",
            workspaceId = WORKSPACE_ONE,
        )

    private fun board(
        id: Int,
        workspaceId: Int,
    ) = Board(id = id, workspaceId = workspaceId, name = "Board $id")

    private companion object {
        const val WORKSPACE_ONE = 1
        const val WORKSPACE_TWO = 2

        fun workspace(id: Int) = Workspace(id = id, name = "Workspace $id")
    }
}
