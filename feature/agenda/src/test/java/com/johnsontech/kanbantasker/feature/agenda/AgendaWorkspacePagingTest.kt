package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceViewport
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AgendaWorkspacePagingTest {
    private val dispatcher = StandardTestDispatcher()
    private val agenda = mockk<AgendaRepository>()
    private val boards = mockk<BoardRepository>()
    private val workspaces = mockk<WorkspaceRepository>()
    private val catalog = mockk<WorkspaceCatalogRepository>()
    private val selected = MutableStateFlow<Int?>(1)

    @Before fun prepare() {
        Dispatchers.setMain(dispatcher)
        every { workspaces.workspaces } returns MutableStateFlow(listOf(Workspace(1, "Original")))
        every { workspaces.selectedWorkspaceId } returns selected
        every { catalog.collectionOwner } returns MutableStateFlow(CollectionOwner("local", 1, 1, 1))
        coEvery { agenda.today(any()) } returns Outcome.Success(TodayAgenda())
        coEvery { agenda.myPlate(any()) } returns Outcome.Success(MyPlateAgenda())
        coEvery { catalog.page(any(), expectedOwner = any()) } returns
            Outcome.Success(
                WorkspaceCatalogPage(CollectionPage(listOf(Workspace(800, "Remote choice")), null, "v1", 1), 1, 0),
            )
        coEvery { workspaces.select(800) } coAnswers {
            selected.value = 800
            Outcome.Success(Unit)
        }
    }

    @After fun finish() = Dispatchers.resetMain()

    @Test fun `Today fetches only open choices and selects a result missing from startup cache`() =
        runTest(dispatcher) {
            val model = TodayViewModel(agenda, workspaces, boards, workspaceCatalog = catalog)
            runCurrent()
            coVerify(exactly = 0) { catalog.page(any(), expectedOwner = any()) }
            model.openWorkspaceSelector()
            runCurrent()
            assertEquals(
                listOf(800),
                model.state.value.workspaceChoices
                    ?.items
                    ?.map { it.id },
            )
            model.selectWorkspace(800)
            runCurrent()
            assertEquals(800, selected.value)
            assertFalse(model.state.value.workspaceSelectorVisible)
            assertTrue(
                model.state.value.workspaceChoices
                    ?.items
                    ?.isEmpty() == true,
            )
        }

    @Test fun `My Plate fetches only open choices and selects a result missing from startup cache`() =
        runTest(dispatcher) {
            val model = MyPlateViewModel(agenda, workspaces, boards, workspaceCatalog = catalog)
            runCurrent()
            coVerify(exactly = 0) { catalog.page(any(), expectedOwner = any()) }
            model.openWorkspaceSelector()
            runCurrent()
            assertEquals(
                listOf(800),
                model.state.value.workspaceChoices
                    ?.items
                    ?.map { it.id },
            )
            model.selectWorkspace(800)
            runCurrent()
            assertEquals(800, selected.value)
            assertFalse(model.state.value.workspaceSelectorVisible)
            assertTrue(
                model.state.value.workspaceChoices
                    ?.items
                    ?.isEmpty() == true,
            )
        }

    @Test fun `Today quick task destination is discovered without changing agenda or global workspace`() =
        runTest(dispatcher) {
            coEvery { boards.refresh(800) } returns Outcome.Success(listOf(Board(id = 22, workspaceId = 800, name = "Destination")))
            val model = TodayViewModel(agenda, workspaces, boards, workspaceCatalog = catalog)
            runCurrent()
            model.selectAllWorkspaces()
            model.requestQuickTask()
            runCurrent()
            assertEquals(TodayQuickTaskPicker.WORKSPACE, model.state.value.quickTask.picker)
            model.selectQuickTaskWorkspace(800)
            runCurrent()
            assertEquals(800, model.state.value.quickTask.workspaceId)
            assertEquals(
                listOf(22),
                model.state.value.quickTask.boards
                    .map { it.id },
            )
            assertEquals(1, selected.value)
            assertEquals(TodayWorkspaceScope.ALL, model.state.value.scope)
            assertTrue(
                model.state.value.workspaceChoices
                    ?.items
                    ?.isEmpty() == true,
            )
        }

    @Test fun `My Plate quick task destination is discovered without changing agenda or global workspace`() =
        runTest(dispatcher) {
            coEvery { boards.refresh(800) } returns Outcome.Success(listOf(Board(id = 22, workspaceId = 800, name = "Destination")))
            val model = MyPlateViewModel(agenda, workspaces, boards, workspaceCatalog = catalog)
            runCurrent()
            model.selectAllWorkspaces()
            model.requestQuickTask()
            runCurrent()
            assertEquals(AgendaQuickTaskPicker.WORKSPACE, model.state.value.quickTask.picker)
            model.selectQuickTaskWorkspace(800)
            runCurrent()
            assertEquals(800, model.state.value.quickTask.workspaceId)
            assertEquals(
                listOf(22),
                model.state.value.quickTask.boards
                    .map { it.id },
            )
            assertEquals(1, selected.value)
            assertEquals(MyPlateWorkspaceScope.ALL, model.state.value.scope)
            assertTrue(
                model.state.value.workspaceChoices
                    ?.items
                    ?.isEmpty() == true,
            )
        }

    @Test fun `Today single-board shortcut reads page and exact metadata without a legacy board refresh`() =
        runTest(dispatcher) {
            val catalog = singleBoardCatalog()
            val model = TodayViewModel(agenda, workspaces, boards, boardCatalog = catalog)
            runCurrent()
            model.requestQuickTask()
            runCurrent()
            assertEquals(TodayNavigationIntent.OpenTaskEditor(1, 22), model.state.value.navigationIntent)
            coVerify(exactly = 0) { boards.refresh(any()) }
            coVerify(exactly = 1) { catalog.metadata(1, 22, expectedOwner = any()) }
        }

    @Test fun `My Plate single-board shortcut reads page and exact metadata without a legacy board refresh`() =
        runTest(dispatcher) {
            val catalog = singleBoardCatalog()
            val model = MyPlateViewModel(agenda, workspaces, boards, boardCatalog = catalog)
            runCurrent()
            model.requestQuickTask()
            runCurrent()
            assertEquals(MyPlateNavigationIntent.OpenTaskEditor(1, 22), model.state.value.navigationIntent)
            coVerify(exactly = 0) { boards.refresh(any()) }
            coVerify(exactly = 1) { catalog.metadata(1, 22, expectedOwner = any()) }
        }

    @Test fun `Today workspace actions preserve off-window current context across Next Previous and Start`() =
        runTest(dispatcher) {
            navigationPages()
            val model = TodayViewModel(agenda, workspaces, boards, workspaceCatalog = catalog)
            runCurrent()
            model.openWorkspaceSelector()
            runCurrent()
            checkNavigation(model.workspaceChoiceActions()) { requireNotNull(model.state.value.workspaceChoices) }
        }

    @Test fun `My Plate workspace actions preserve off-window current context across Next Previous and Start`() =
        runTest(dispatcher) {
            navigationPages()
            val model = MyPlateViewModel(agenda, workspaces, boards, workspaceCatalog = catalog)
            runCurrent()
            model.openWorkspaceSelector()
            runCurrent()
            checkNavigation(model.workspaceChoiceActions()) { requireNotNull(model.state.value.workspaceChoices) }
        }

    private suspend fun kotlinx.coroutines.test.TestScope.checkNavigation(
        actions: WorkspaceChoiceActions,
        state: () -> WorkspaceChoiceState,
    ) {
        actions.loadMore()
        runCurrent()
        assertEquals(100, state().items.size)
        val window = state()
        actions.observe(WorkspaceChoiceViewport(1010, 7, window.readerGeneration, window.publication))
        actions.retry()
        runCurrent()
        assertTrue(state().hasEarlier)
        actions.loadEarlier()
        runCurrent()
        assertEquals(1000, state().items.first().id)
        actions.startOfList()
        runCurrent()
        assertEquals(50, state().items.size)
        assertEquals(100, state().totalCount)
        assertEquals(1, selected.value)
        coVerify(exactly = 2) {
            catalog.page(
                match { it.query == "" && it.cursor == null && it.anchorWorkspaceId == null && it.beforeWorkspaceId == 1010 },
                any(),
            )
        }
        coVerify(exactly = 0) { workspaces.select(any()) }
    }

    private fun navigationPages() {
        coEvery { catalog.page(any(), any()) } coAnswers {
            val query = firstArg<WorkspaceCatalogQuery>()
            val anchor = query.anchorWorkspaceId
            val before = query.beforeWorkspaceId
            val start = (anchor ?: 1000) + if (query.cursor == null) 0 else 50
            val rows =
                if (before !=
                    null
                ) {
                    (1000 until before).toList().takeLast(50)
                } else {
                    (start until (start + 50).coerceAtMost(1100)).toList()
                }
            val next = if (before == null && start + 50 < 1100) "next" else null
            Outcome.Success(
                WorkspaceCatalogPage(
                    CollectionPage(rows.map { Workspace(it, "Choice $it") }, next, "v1", 100),
                    100,
                    0,
                    anchor != null || before != null,
                ),
            )
        }
    }

    private fun singleBoardCatalog() =
        mockk<BoardCatalogRepository>().also { catalog ->
            every { catalog.collectionOwner } returns MutableStateFlow(CollectionOwner("local", 1, 1, 1))
            coEvery { catalog.page(1, any(), any(), any(), any(), expectedOwner = any()) } returns
                Outcome.Success(
                    BoardCatalogPage(CollectionPage(listOf(BoardCatalogItem(22, 1, "Only board", "Preview")), null, "v1", 1)),
                )
            coEvery { catalog.metadata(1, 22, expectedOwner = any()) } returns
                Outcome.Success(Board(22, workspaceId = 1, name = "Only board"))
        }
}
