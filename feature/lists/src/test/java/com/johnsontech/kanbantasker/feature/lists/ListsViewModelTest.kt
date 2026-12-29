package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListsViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `list editor keeps its draft and typed denial until successful retry`() =
        runTest(dispatcher) {
            val denial =
                AppError.FeatureDenied(
                    message = "Free plans support up to 3 lists.",
                    feature = "max_lists",
                    billingState = "active",
                )
            val existing = TaskList(id = 1, workspaceId = WORKSPACE_ID, name = "Existing")
            val repository = mockk<ListsRepository>()
            every { repository.lists(WORKSPACE_ID) } returns flowOf(listOf(existing))
            coEvery { repository.refresh(WORKSPACE_ID) } returns Outcome.Success(listOf(existing))
            coEvery { repository.saveList(WORKSPACE_ID, any()) } returnsMany
                listOf(
                    Outcome.Failure(denial),
                    Outcome.Success(TaskList(id = 2, workspaceId = WORKSPACE_ID, name = "New")),
                )
            val workspaceRepository = mockk<WorkspaceRepository>()
            every { workspaceRepository.selectedWorkspaceId } returns MutableStateFlow(WORKSPACE_ID)
            val boardRepository = mockk<BoardRepository>()
            every { boardRepository.boards(WORKSPACE_ID) } returns flowOf(emptyList())

            val viewModel = ListsViewModel(repository, boardRepository, workspaceRepository, SavedStateHandle())
            advanceUntilIdle()

            viewModel.onListEditorAction(ListEditorAction.OpenCreate)
            viewModel.onListEditorAction(ListEditorAction.ChangeDraft(TaskListDraft(name = "New", notes = "Draft notes")))
            viewModel.onListEditorAction(ListEditorAction.Save)
            advanceUntilIdle()

            assertEquals(listOf(existing), viewModel.state.value.lists)
            assertListEditor(viewModel, denial, "New", "Draft notes")
            assertEquals(null, viewModel.state.value.error)

            viewModel.onListEditorAction(
                ListEditorAction.ChangeDraft(
                    viewModel.state.value.listEditor!!.draft.copy(
                        name = "New revised",
                        notes = "Revised notes",
                    ),
                ),
            )

            assertListEditor(viewModel, denial, "New revised", "Revised notes")

            viewModel.clearError()

            assertListEditor(viewModel, null, "New revised", "Revised notes")

            viewModel.onListEditorAction(ListEditorAction.Retry)
            advanceUntilIdle()

            assertEquals(null, viewModel.state.value.listEditor)
            coVerify {
                repository.saveList(
                    WORKSPACE_ID,
                    match { it.name == "New revised" && it.notes == "Revised notes" },
                )
            }
        }

    @Test
    fun `list editor sends a canonical color`() =
        runTest(dispatcher) {
            val repository = listRepository()
            coEvery { repository.saveList(WORKSPACE_ID, any()) } returns
                Outcome.Success(TaskList(id = 2, workspaceId = WORKSPACE_ID, name = "New"))
            val viewModel = createViewModel(repository)
            advanceUntilIdle()

            viewModel.onListEditorAction(ListEditorAction.OpenCreate)
            viewModel.onListEditorAction(
                ListEditorAction.ChangeDraft(
                    TaskListDraft(name = "  New  ", colorHex = " 0c66e4 "),
                ),
            )
            viewModel.onListEditorAction(ListEditorAction.Save)
            advanceUntilIdle()

            assertEquals(null, viewModel.state.value.listEditor)
            coVerify(exactly = 1) {
                repository.saveList(
                    WORKSPACE_ID,
                    match { it.name == "New" && it.colorHex == "#0C66E4" },
                )
            }
        }

    @Test
    fun `invalid list color keeps the draft and skips the mutation`() =
        runTest(dispatcher) {
            val repository = listRepository()
            val viewModel = createViewModel(repository)
            advanceUntilIdle()

            viewModel.onListEditorAction(ListEditorAction.OpenCreate)
            viewModel.onListEditorAction(
                ListEditorAction.ChangeDraft(
                    TaskListDraft(name = "New", notes = "Keep this", colorHex = "#123"),
                ),
            )
            viewModel.onListEditorAction(ListEditorAction.Save)
            advanceUntilIdle()

            val editor = requireNotNull(viewModel.state.value.listEditor)
            assertEquals("New", editor.draft.name)
            assertEquals("Keep this", editor.draft.notes)
            assertEquals("#123", editor.draft.colorHex)
            assertEquals(AppError.Validation("Choose a valid list color."), editor.failure)
            coVerify(exactly = 0) { repository.saveList(any(), any()) }
        }

    @Test
    fun `list item editor keeps its draft on failure and closes once on success`() =
        runTest(dispatcher) {
            val denial = AppError.FeatureDenied("Item limit reached", "max_list_items", "limited")
            val existing = TaskList(id = 1, workspaceId = WORKSPACE_ID, name = "Existing")
            val repository = mockk<ListsRepository>()
            every { repository.lists(WORKSPACE_ID) } returns flowOf(listOf(existing))
            coEvery { repository.refresh(WORKSPACE_ID) } returns Outcome.Success(listOf(existing))
            coEvery { repository.saveItem(WORKSPACE_ID, any()) } returnsMany
                listOf(
                    Outcome.Failure(denial),
                    Outcome.Success(TaskListItem(id = 3, listId = 1, title = "Draft item")),
                )
            val viewModel = createViewModel(repository)
            advanceUntilIdle()

            viewModel.onListItemEditorAction(ListItemEditorAction.OpenCreate(listId = 1))
            viewModel.onListItemEditorAction(
                ListItemEditorAction.ChangeDraft(
                    TaskListItemDraft(listId = 1, title = "Draft item", notes = "Keep this"),
                ),
            )
            viewModel.onListItemEditorAction(ListItemEditorAction.Save)
            advanceUntilIdle()

            assertItemEditor(viewModel, denial, "Draft item", "Keep this")

            viewModel.onListItemEditorAction(
                ListItemEditorAction.ChangeDraft(
                    viewModel.state.value.itemEditor!!.draft.copy(
                        title = "Draft item revised",
                        notes = "Still retained",
                    ),
                ),
            )

            assertItemEditor(viewModel, denial, "Draft item revised", "Still retained")

            viewModel.clearError()

            assertItemEditor(viewModel, null, "Draft item revised", "Still retained")

            viewModel.onListItemEditorAction(ListItemEditorAction.Retry)
            advanceUntilIdle()
            assertEquals(null, viewModel.state.value.itemEditor)
            coVerify {
                repository.saveItem(
                    WORKSPACE_ID,
                    match { it.title == "Draft item revised" && it.notes == "Still retained" },
                )
            }
        }

    @Test
    fun `list and item editor drafts restore from saved state`() =
        runTest(dispatcher) {
            val existing = TaskList(id = 1, workspaceId = WORKSPACE_ID, name = "Existing")
            val repository = mockk<ListsRepository>()
            every { repository.lists(WORKSPACE_ID) } returns flowOf(listOf(existing))
            coEvery { repository.refresh(WORKSPACE_ID) } returns Outcome.Success(listOf(existing))
            val workspaceRepository = mockk<WorkspaceRepository>()
            every { workspaceRepository.selectedWorkspaceId } returns MutableStateFlow(WORKSPACE_ID)
            val boardRepository = mockk<BoardRepository>()
            every { boardRepository.boards(WORKSPACE_ID) } returns flowOf(emptyList())
            val savedState = SavedStateHandle()
            val first = ListsViewModel(repository, boardRepository, workspaceRepository, savedState)
            advanceUntilIdle()

            first.onListEditorAction(ListEditorAction.OpenCreate)
            first.onListEditorAction(ListEditorAction.ChangeDraft(TaskListDraft(name = "Restored", notes = "Still here")))
            val recreated = ListsViewModel(repository, boardRepository, workspaceRepository, savedState)
            advanceUntilIdle()
            assertEquals(
                "Restored",
                recreated.state.value.listEditor
                    ?.draft
                    ?.name,
            )
            assertEquals(
                "Still here",
                recreated.state.value.listEditor
                    ?.draft
                    ?.notes,
            )

            recreated.onListEditorAction(ListEditorAction.Dismiss)
            recreated.onListItemEditorAction(ListItemEditorAction.OpenCreate(existing.id))
            recreated.onListItemEditorAction(
                ListItemEditorAction.ChangeDraft(
                    TaskListItemDraft(
                        listId = existing.id,
                        title = "Restored item",
                        tags = "mobile, important",
                        recurrenceKind = "Weekly",
                        recurrenceInterval = 2,
                    ),
                ),
            )
            val itemRecreated = ListsViewModel(repository, boardRepository, workspaceRepository, savedState)
            advanceUntilIdle()
            assertEquals(
                "Restored item",
                itemRecreated.state.value.itemEditor
                    ?.draft
                    ?.title,
            )
            assertEquals(
                "mobile, important",
                itemRecreated.state.value.itemEditor
                    ?.draft
                    ?.tags,
            )

            itemRecreated.onListItemEditorAction(ListItemEditorAction.Dismiss)
        }

    @Test
    fun `loaded mutation error can be consumed`() =
        runTest(dispatcher) {
            val existing = TaskList(id = 1, workspaceId = WORKSPACE_ID, name = "Existing")
            val repository = mockk<ListsRepository>()
            every { repository.lists(WORKSPACE_ID) } returns flowOf(listOf(existing))
            coEvery { repository.refresh(WORKSPACE_ID) } returns Outcome.Success(listOf(existing))
            val denied = AppError.FeatureDenied("List limit reached", "max_lists", "limited")
            coEvery { repository.archiveList(WORKSPACE_ID, existing.id) } returns Outcome.Failure(denied)
            val viewModel = createViewModel(repository)
            advanceUntilIdle()

            viewModel.archiveList(existing.id)
            advanceUntilIdle()
            assertEquals(denied, viewModel.state.value.error)

            viewModel.clearError()
            assertEquals(null, viewModel.state.value.error)
        }

    @Test
    fun `conversion requires a destination column and retains draft until successful retry`() =
        runTest(dispatcher) {
            val repository = listRepository()
            val board = Board(id = 21, workspaceId = WORKSPACE_ID, name = "Product")
            val columns =
                listOf(
                    KanbanColumn(id = 1, boardId = board.id, columnName = "Open", position = 0),
                    KanbanColumn(id = 2, boardId = board.id, columnName = "Done", position = 1),
                )
            val boardRepository = mockk<BoardRepository>()
            every { boardRepository.boards(WORKSPACE_ID) } returns flowOf(listOf(board))
            coEvery { boardRepository.refreshBoard(WORKSPACE_ID, board.id) } returns
                Outcome.Success(BoardSnapshot(board, columns, emptyList(), emptyList()))
            val failure = AppError.Network("Try again")
            coEvery {
                repository.convertToTask(WORKSPACE_ID, 4, 9, board.id, "Done")
            } returnsMany
                listOf(
                    Outcome.Failure(failure),
                    Outcome.Success(KanbanTask(id = 99, boardId = board.id, title = "Ship", category = "Done")),
                )
            val viewModel = createViewModel(repository, boardRepository)
            advanceUntilIdle()

            viewModel.onConversionAction(ListConversionAction.Open(4, TaskListItem(id = 9, listId = 4, title = "Ship")))
            advanceUntilIdle()
            assertEquals(
                "Open",
                viewModel.state.value.conversionEditor
                    ?.selectedColumnName,
            )

            viewModel.onConversionAction(ListConversionAction.SelectColumn("Done"))
            viewModel.onConversionAction(ListConversionAction.Submit)
            advanceUntilIdle()

            assertEquals(
                "Done",
                viewModel.state.value.conversionEditor
                    ?.selectedColumnName,
            )
            assertEquals(
                failure,
                viewModel.state.value.conversionEditor
                    ?.failure,
            )

            viewModel.onConversionAction(ListConversionAction.Retry)
            advanceUntilIdle()

            assertEquals(null, viewModel.state.value.conversionEditor)
            coVerify(exactly = 2) {
                repository.convertToTask(WORKSPACE_ID, 4, 9, board.id, "Done")
            }
        }

    private fun createViewModel(
        repository: ListsRepository,
        boardRepository: BoardRepository? = null,
    ): ListsViewModel {
        val workspaceRepository = mockk<WorkspaceRepository>()
        every { workspaceRepository.selectedWorkspaceId } returns MutableStateFlow(WORKSPACE_ID)
        val boards =
            boardRepository ?: mockk<BoardRepository>().also {
                every { it.boards(WORKSPACE_ID) } returns flowOf(emptyList())
            }
        return ListsViewModel(repository, boards, workspaceRepository, SavedStateHandle())
    }

    private fun listRepository(): ListsRepository {
        val repository = mockk<ListsRepository>()
        every { repository.lists(WORKSPACE_ID) } returns flowOf(emptyList())
        coEvery { repository.refresh(WORKSPACE_ID) } returns Outcome.Success(emptyList())
        return repository
    }
}

private fun assertListEditor(
    viewModel: ListsViewModel,
    failure: AppError?,
    name: String,
    notes: String,
) {
    val editor = requireNotNull(viewModel.state.value.listEditor)
    assertEquals(failure, editor.failure)
    assertEquals(name, editor.draft.name)
    assertEquals(notes, editor.draft.notes)
}

private fun assertItemEditor(
    viewModel: ListsViewModel,
    failure: AppError?,
    title: String,
    notes: String,
) {
    val editor = requireNotNull(viewModel.state.value.itemEditor)
    assertEquals(failure, editor.failure)
    assertEquals(title, editor.draft.title)
    assertEquals(notes, editor.draft.notes)
}

private const val WORKSPACE_ID = 7
