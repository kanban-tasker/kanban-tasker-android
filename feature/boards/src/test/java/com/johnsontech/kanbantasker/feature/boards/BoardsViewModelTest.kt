package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.common.map
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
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
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BoardsViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val boardRepository = mockk<BoardRepository>()
    private val catalogRepository = mockk<BoardCatalogRepository>()
    private val owner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
    private val workspaceRepository = mockk<WorkspaceRepository>()
    private val workspaceCatalogRepository = mockk<com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository>()
    private val selectedWorkspaceId = MutableStateFlow<Int?>(WORKSPACE_ONE)
    private val workspaces = MutableStateFlow(listOf(workspace(WORKSPACE_ONE), workspace(WORKSPACE_TWO)))
    private val workspaceOneBoards = MutableStateFlow<List<Board>>(emptyList())
    private val workspaceTwoBoards = MutableStateFlow<List<Board>>(emptyList())

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { workspaceRepository.selectedWorkspaceId } returns selectedWorkspaceId
        every { workspaceRepository.workspaces } returns workspaces
        every { workspaceCatalogRepository.collectionOwner } returns owner
        every { boardRepository.boards(WORKSPACE_ONE) } returns workspaceOneBoards
        every { boardRepository.boards(WORKSPACE_TWO) } returns workspaceTwoBoards
        every { catalogRepository.collectionOwner } returns owner
        coEvery { catalogRepository.page(any(), any(), any(), any(), any(), any()) } coAnswers {
            boardRepository.refresh(firstArg()).map { boards ->
                val items =
                    boards.map {
                        BoardCatalogItem(
                            it.id,
                            requireNotNull(it.workspaceId),
                            it.name,
                            it.notes.orEmpty(),
                            legacyDetails = it,
                        )
                    }
                BoardCatalogPage(CollectionPage(items, null, "test", items.size), items.size, 0)
            }
        }
        coEvery { catalogRepository.metadata(any(), any(), expectedOwner = any()) } coAnswers {
            val id = secondArg<Int>()
            boardRepository.refresh(firstArg()).map { boards -> requireNotNull(boards.firstOrNull { it.id == id }) }
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `modern catalog does not enumerate full boards and editor reads complete metadata`() =
        runTest(dispatcher) {
            val summary = BoardCatalogItem(11, WORKSPACE_ONE, "Preview name", "Truncated")
            coEvery { catalogRepository.page(any(), any(), any(), any(), any(), any()) } returns
                Outcome.Success(BoardCatalogPage(CollectionPage(listOf(summary), "next", "v1", 300), 400, 20))
            val complete = board(11, WORKSPACE_ONE, "Full name").copy(notes = "Full notes ".repeat(200))
            coEvery { catalogRepository.metadata(WORKSPACE_ONE, 11, expectedOwner = any()) } returns Outcome.Success(complete)
            val viewModel = newViewModel()
            advanceUntilIdle()
            assertEquals(
                300,
                viewModel.state.value.catalog
                    ?.totalCount,
            )
            assertEquals(
                420,
                viewModel.state.value.catalog
                    ?.allBoardCount,
            )
            assertTrue(
                viewModel.state.value.boards
                    .isEmpty(),
            )
            viewModel.openCatalogEdit(summary)
            advanceUntilIdle()
            assertEquals(complete, viewModel.state.value.editor.original)
            assertEquals(complete.notes, viewModel.state.value.editor.description)
            coVerify(exactly = 0) { boardRepository.refresh(any()) }
        }

    @Test fun `workspace choices are loaded only when opened with complete server counts`() =
        runTest(dispatcher) {
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(emptyList())
            coEvery { workspaceCatalogRepository.page(any(), expectedOwner = any()) } returns
                Outcome.Success(
                    com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage(
                        CollectionPage(listOf(workspace(800)), "next-choice", "v1", 300),
                        300,
                        0,
                    ),
                )
            val viewModel = newViewModel()
            advanceUntilIdle()
            coVerify(exactly = 0) { workspaceCatalogRepository.page(any(), expectedOwner = any()) }
            viewModel.openWorkspaceChoices()
            advanceUntilIdle()
            assertEquals(
                300,
                viewModel.state.value.workspaceChoices
                    ?.totalCount,
            )
            assertEquals(
                listOf(800),
                viewModel.state.value.workspaceChoices
                    ?.items
                    ?.map { it.id },
            )
            viewModel.closeWorkspaceChoices()
            advanceUntilIdle()
            assertTrue(
                viewModel.state.value.workspaceChoices
                    ?.items
                    ?.isEmpty() == true,
            )
        }

    @Test
    fun `late metadata cannot open another account editor and owner replacement clears persisted draft`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(emptyList())
            val deferred = CompletableDeferred<Outcome<Board>>()
            coEvery { catalogRepository.metadata(WORKSPACE_ONE, 11, expectedOwner = any()) } coAnswers
                { withContext(NonCancellable) { deferred.await() } }
            val viewModel = newViewModel(saved)
            advanceUntilIdle()
            viewModel.openCreate()
            viewModel.updateEditorName("Old account draft")
            viewModel.openCatalogEdit(BoardCatalogItem(11, WORKSPACE_ONE, "Preview", "Preview"))
            runCurrent()
            owner.value = CollectionOwner("test", 2, 2, 2)
            runCurrent()
            deferred.complete(Outcome.Success(board(11, WORKSPACE_ONE, "Old complete")))
            advanceUntilIdle()
            assertFalse(viewModel.state.value.editor.visible)
            val reopened = newViewModel(saved)
            advanceUntilIdle()
            assertFalse(reopened.state.value.editor.visible)
        }

    @Test
    fun `exact metadata denial removes cached catalog and does not open preview editor`() =
        runTest(dispatcher) {
            val complete = board(11, WORKSPACE_ONE, "Known")
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(listOf(complete))
            coEvery { catalogRepository.metadata(WORKSPACE_ONE, 11, expectedOwner = any()) } returns Outcome.Failure(AppError.NotFound())
            val viewModel = newViewModel()
            advanceUntilIdle()
            viewModel.openCatalogEdit(
                viewModel.state.value.libraryBoards
                    .first(),
            )
            advanceUntilIdle()
            assertTrue(
                viewModel.state.value.libraryBoards
                    .isEmpty(),
            )
            assertFalse(viewModel.state.value.editor.visible)
            assertEquals(
                null,
                viewModel.state.value.catalog
                    ?.totalCount,
            )
        }

    @Test
    fun `uncertain board creation survives recreation without permitting duplicate replay`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(emptyList())
            coEvery { boardRepository.createBoard(any(), any(), any()) } returns Outcome.Failure(AppError.Network("No acknowledgement"))
            val first = newViewModel(saved)
            advanceUntilIdle()
            first.openCreate()
            first.updateEditorName("Maybe saved")
            first.submitEditor()
            advanceUntilIdle()
            assertTrue(first.state.value.editor.uncertainCreate)
            val restarted = newViewModel(saved)
            advanceUntilIdle()
            assertTrue(restarted.state.value.editor.uncertainCreate)
            restarted.submitEditor()
            advanceUntilIdle()
            coVerify(exactly = 1) { boardRepository.createBoard(any(), any(), any()) }
        }

    @Test
    fun `in flight create remains non replayable through owner refresh and restart`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            val accepted = CompletableDeferred<Outcome<Board>>()
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(emptyList())
            coEvery { boardRepository.createBoard(any(), any(), any()) } coAnswers { accepted.await() }
            val first = newViewModel(saved)
            advanceUntilIdle()
            first.openCreate()
            first.updateEditorName("Pending create")
            first.submitEditor()
            runCurrent()

            owner.value = CollectionOwner("test", 1, 2, 2)
            runCurrent()
            assertTrue(first.state.value.editor.uncertainCreate)
            first.submitEditor()
            owner.value = null
            runCurrent()
            owner.value = CollectionOwner("test", 1, 3, 3)
            runCurrent()
            val restarted = newViewModel(saved)
            runCurrent()
            assertTrue(restarted.state.value.editor.uncertainCreate)
            assertFalse(restarted.state.value.editor.canSubmit)
            restarted.submitEditor()

            accepted.complete(Outcome.Success(board(12, WORKSPACE_ONE, "Pending create")))
            advanceUntilIdle()
            assertTrue(restarted.state.value.editor.uncertainCreate)
            coVerify(exactly = 1) { boardRepository.createBoard(any(), any(), any()) }
        }

    @Test
    fun `access loss hides edit draft while matching owner recovery restores it`() =
        runTest(dispatcher) {
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(emptyList())
            val viewModel = newViewModel()
            advanceUntilIdle()
            viewModel.openCreate()
            viewModel.updateEditorName("My draft")
            owner.value = null
            runCurrent()
            assertFalse(viewModel.state.value.editor.visible)
            owner.value = CollectionOwner("test", 1, 2, 2)
            advanceUntilIdle()
            assertTrue(viewModel.state.value.editor.visible)
            assertEquals("My draft", viewModel.state.value.editor.name)
        }

    @Test
    fun `workspace switch rejects stale refresh completion`() =
        runTest(dispatcher) {
            val first = CompletableDeferred<Outcome<List<Board>>>()
            val second = CompletableDeferred<Outcome<List<Board>>>()
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } coAnswers {
                withContext(NonCancellable) { first.await() }
            }
            coEvery { boardRepository.refresh(WORKSPACE_TWO) } coAnswers {
                withContext(NonCancellable) { second.await() }
            }
            val viewModel = newViewModel()
            runCurrent()

            selectedWorkspaceId.value = WORKSPACE_TWO
            runCurrent()
            second.complete(Outcome.Success(listOf(board(22, WORKSPACE_TWO, "Current"))))
            runCurrent()
            first.complete(Outcome.Success(listOf(board(11, WORKSPACE_ONE, "Stale"))))
            advanceUntilIdle()

            assertEquals(WORKSPACE_TWO, viewModel.state.value.workspaceId)
            assertEquals(
                listOf("Current"),
                viewModel.state.value.boards
                    .map(Board::name),
            )
        }

    @Test
    fun `submission from old workspace cannot close current editor`() =
        runTest(dispatcher) {
            val oldCreate = CompletableDeferred<Outcome<Board>>()
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(emptyList())
            coEvery { boardRepository.createBoard(WORKSPACE_ONE, "Old draft", any()) } coAnswers {
                withContext(NonCancellable) { oldCreate.await() }
            }
            val viewModel = newViewModel()
            advanceUntilIdle()
            viewModel.openCreate()
            viewModel.updateEditorName("Old draft")
            viewModel.submitEditor()
            runCurrent()

            selectedWorkspaceId.value = WORKSPACE_TWO
            advanceUntilIdle()
            viewModel.openCreate()
            viewModel.updateEditorName("Current draft")
            oldCreate.complete(Outcome.Success(board(11, WORKSPACE_ONE, "Old draft")))
            advanceUntilIdle()

            val state = viewModel.state.value
            assertEquals(WORKSPACE_TWO, state.workspaceId)
            assertTrue(state.editor.visible)
            assertEquals("Current draft", state.editor.name)
        }

    @Test
    fun `failed archive retains operation-specific retry`() =
        runTest(dispatcher) {
            val failure = AppError.Network("Cloud unavailable")
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns Outcome.Success(listOf(board(11, WORKSPACE_ONE, "Board")))
            coEvery { boardRepository.archiveBoard(WORKSPACE_ONE, 11) } returns Outcome.Failure(failure)
            val viewModel = newViewModel()
            advanceUntilIdle()

            viewModel.archive(11)
            advanceUntilIdle()

            assertSame(failure, viewModel.state.value.error)
            assertEquals(BoardsRetryAction.Archive(11), viewModel.state.value.retryAction)
        }

    @Test
    fun `deleting selected last board clears its detail without reading removed metadata`() =
        runTest(dispatcher) {
            val item = board(11, WORKSPACE_ONE, "Disposable board")
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns Outcome.Success(listOf(item))
            coEvery { boardRepository.archiveBoard(WORKSPACE_ONE, 11) } returns Outcome.Success(Unit)
            val model = newViewModel()
            advanceUntilIdle()
            model.inspectBoard(
                model.state.value.libraryBoards
                    .single(),
            )
            advanceUntilIdle()
            model.rememberViewport(BoardCatalogViewport(11, 0))
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns Outcome.Success(emptyList())
            model.archive(11)
            advanceUntilIdle()
            assertEquals(null, model.state.value.detail.selection)
            assertEquals(
                null,
                model.state.value.catalog
                    ?.error,
            )
            assertEquals(
                0,
                model.state.value.catalog
                    ?.totalCount,
            )
            assertEquals(
                WORKSPACE_ONE,
                model.state.value.selectedWorkspace
                    ?.id,
            )
            coVerify(exactly = 1) { catalogRepository.metadata(WORKSPACE_ONE, 11, expectedOwner = any()) }
        }

    @Test
    fun `board edit draft restores only for its workspace and reconciles authoritative board`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val original = board(11, WORKSPACE_ONE, "Original")
            val authoritative = original.copy(name = "Server name", notes = "Server notes")
            val failure = AppError.Network("Cloud unavailable")
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns Outcome.Success(listOf(authoritative))
            coEvery { boardRepository.updateBoard(WORKSPACE_ONE, any()) } returns Outcome.Failure(failure)
            val firstViewModel = newViewModel(savedState)
            advanceUntilIdle()
            firstViewModel.openEdit(original)
            firstViewModel.updateEditorName("Draft name")
            firstViewModel.updateEditorDescription("Draft notes")
            firstViewModel.submitEditor()
            advanceUntilIdle()
            assertSame(failure, firstViewModel.state.value.editor.error)
            firstViewModel.updateEditorName("Revised draft name")
            firstViewModel.updateEditorDescription("Revised draft notes")
            assertSame(failure, firstViewModel.state.value.editor.error)

            val restoredViewModel = newViewModel(savedState)
            advanceUntilIdle()

            val editor = restoredViewModel.state.value.editor
            assertTrue(editor.visible)
            assertEquals("Revised draft name", editor.name)
            assertEquals("Revised draft notes", editor.description)
            assertEquals("Server name", editor.original?.name)
            assertFalse(editor.submitting)
            assertEquals(null, editor.error)

            firstViewModel.clearError()
            assertEquals(null, firstViewModel.state.value.editor.error)
            assertEquals("Revised draft name", firstViewModel.state.value.editor.name)
            assertTrue(firstViewModel.state.value.editor.visible)
        }

    @Test
    fun `board draft is cleared when selected workspace no longer owns it`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(emptyList())
            val firstViewModel = newViewModel(savedState)
            advanceUntilIdle()
            firstViewModel.openCreate()
            firstViewModel.updateEditorName("Workspace one draft")

            selectedWorkspaceId.value = WORKSPACE_TWO
            val otherWorkspaceViewModel = newViewModel(savedState)
            advanceUntilIdle()

            assertEquals(WORKSPACE_TWO, otherWorkspaceViewModel.state.value.workspaceId)
            assertFalse(otherWorkspaceViewModel.state.value.editor.visible)

            selectedWorkspaceId.value = WORKSPACE_ONE
            val returnedViewModel = newViewModel(savedState)
            advanceUntilIdle()
            assertFalse(returnedViewModel.state.value.editor.visible)
        }

    @Test
    fun `successful board save clears restored draft exactly once`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val created = board(12, WORKSPACE_ONE, "Created")
            coEvery { boardRepository.refresh(WORKSPACE_ONE) } returns Outcome.Success(emptyList())
            coEvery { boardRepository.createBoard(WORKSPACE_ONE, "Created", "Notes") } returns Outcome.Success(created)
            val firstViewModel = newViewModel(savedState)
            advanceUntilIdle()
            firstViewModel.openCreate()
            firstViewModel.updateEditorName("Created")
            firstViewModel.updateEditorDescription("Notes")
            firstViewModel.submitEditor()
            advanceUntilIdle()

            assertFalse(firstViewModel.state.value.editor.visible)

            val restoredViewModel = newViewModel(savedState)
            advanceUntilIdle()
            assertFalse(restoredViewModel.state.value.editor.visible)
            coVerify(exactly = 1) { boardRepository.createBoard(WORKSPACE_ONE, "Created", "Notes") }
        }

    @Test fun `workspace action wiring preserves current off-window ID across both directions and Start`() =
        runTest(dispatcher) {
            coEvery { boardRepository.refresh(any()) } returns Outcome.Success(emptyList())
            coEvery { workspaceCatalogRepository.page(any(), any()) } coAnswers {
                workspaceNavigationPage(firstArg())
            }
            val model = newViewModel()
            runCurrent()
            model.openWorkspaceChoices()
            runCurrent()
            val actions = model.workspaceChoiceActions()
            actions.loadMore()
            runCurrent()
            assertEquals(
                100,
                model.state.value.workspaceChoices!!
                    .items.size,
            )
            val window = model.state.value.workspaceChoices!!
            actions.observe(
                com.johnsontech.kanbantasker.core.ui
                    .WorkspaceChoiceViewport(1010, 7, window.readerGeneration, window.publication),
            )
            actions.retry()
            runCurrent()
            assertTrue(
                model.state.value.workspaceChoices!!
                    .hasEarlier,
            )
            actions.loadEarlier()
            runCurrent()
            assertEquals(
                1000,
                model.state.value.workspaceChoices!!
                    .items
                    .first()
                    .id,
            )
            actions.startOfList()
            runCurrent()
            assertEquals(
                50,
                model.state.value.workspaceChoices!!
                    .items.size,
            )
            assertEquals(WORKSPACE_ONE, selectedWorkspaceId.value)
            coVerify(exactly = 2) {
                workspaceCatalogRepository.page(
                    match { it.query == "" && it.cursor == null && it.anchorWorkspaceId == null && it.beforeWorkspaceId == 1010 },
                    any(),
                )
            }
            coVerify(exactly = 0) { workspaceRepository.select(any()) }
        }

    private fun workspaceNavigationPage(
        query: com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery,
    ): Outcome<com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage> {
        val anchor = query.anchorWorkspaceId
        val before = query.beforeWorkspaceId
        val start = (anchor ?: 1000) + if (query.cursor == null) 0 else 50
        val rows = if (before != null) (1000 until before).toList().takeLast(50) else (start until (start + 50).coerceAtMost(1100)).toList()
        val next = if (before == null && start + 50 < 1100) "next" else null
        return Outcome.Success(
            com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage(
                CollectionPage(rows.map(::workspace), next, "v1", 100),
                100,
                0,
                anchor != null || before != null,
            ),
        )
    }

    private fun newViewModel(savedState: SavedStateHandle = SavedStateHandle()) =
        BoardsViewModel(boardRepository, workspaceRepository, savedState, catalogRepository, workspaceCatalogRepository)

    private companion object {
        const val WORKSPACE_ONE = 1
        const val WORKSPACE_TWO = 2

        fun workspace(id: Int) = Workspace(id = id, name = "Workspace $id")

        fun board(
            id: Int,
            workspaceId: Int,
            name: String,
        ) = Board(id = id, workspaceId = workspaceId, name = name)
    }
}
