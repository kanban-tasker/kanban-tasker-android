package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnMutationRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardColumnMutation
import com.johnsontech.kanbantasker.core.model.BoardColumnMutationResult
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.TaskOrder
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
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
class BoardViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<BoardRepository>()
    private val catalog = mockk<BoardCatalogRepository>()
    private val source = BoardViewModelReadFixture()
    private val models = mutableListOf<BoardViewModel>()
    private val columns = mockk<BoardColumnPageRepository>()
    private val moves = mockk<BoardTaskMoveRepository>()
    private val tasks = mockk<BoardTaskPageRepository>()
    private val mutations = mockk<BoardColumnMutationRepository>()
    private val owner = source.collectionOwner

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { catalog.collectionOwner } returns owner
        every { columns.collectionOwner } returns owner
        every { moves.collectionOwner } returns owner
        every { tasks.collectionOwner } returns owner
        coEvery { columns.page(any(), any(), any(), any()) } coAnswers {
            source.page(firstArg<Int>(), secondArg<Int>(), thirdArg<com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery>(), arg(3))
        }
        coEvery { tasks.page(any(), any(), any()) } coAnswers {
            source.page(firstArg<Int>(), secondArg<com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery>(), thirdArg())
        }
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initial refresh coalesces metadata and never enumerates a snapshot`() =
        runTest(dispatcher) {
            val held = CompletableDeferred<Outcome<Board>>()
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } coAnswers {
                withContext(NonCancellable) { held.await() }
            }
            val viewModel = newViewModel()
            viewModel.open(WORKSPACE_ID, BOARD_ID)
            runCurrent()
            repeat(100) { viewModel.refresh() }
            runCurrent()
            coVerify(exactly = 1) { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) }
            held.complete(Outcome.Success(metadataFixture(BOARD_ID, "Fresh")))
            settle()
            assertEquals(
                "Fresh",
                viewModel.state.value.read.board
                    ?.name,
            )
            assertFalse(viewModel.state.value.loading)
            coVerify(exactly = 0) { repository.refreshBoard(any(), any()) }
            coVerify(exactly = 0) { repository.snapshot(any(), any()) }
        }

    @Test
    fun `column result from previous board cannot close new editor`() =
        runTest(dispatcher) {
            val oldUpdate = CompletableDeferred<Outcome<BoardColumnMutationResult>>()
            coEvery { catalog.metadata(WORKSPACE_ID, any(), any()) } coAnswers {
                val boardId = secondArg<Int>()
                Outcome.Success(metadataFixture(boardId, "Board $boardId"))
            }
            coEvery {
                mutations.mutate(
                    WORKSPACE_ID,
                    match { it is BoardColumnMutation.Write && it.column.id == COLUMN_ID },
                    any(),
                )
            } coAnswers
                {
                    withContext(NonCancellable) { oldUpdate.await() }
                }
            val viewModel = newViewModel()
            viewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            viewModel.editColumn(column(BOARD_ID, COLUMN_ID))
            viewModel.updateColumnName("Old edit")
            viewModel.saveColumn()
            runCurrent()

            viewModel.open(WORKSPACE_ID, SECOND_BOARD_ID)
            settle()
            viewModel.createColumn()
            viewModel.updateColumnName("New board draft")
            oldUpdate.complete(Outcome.Success(BoardColumnMutationResult(column(BOARD_ID, COLUMN_ID).copy(columnName = "Old edit"), "107")))
            settle()

            val state = viewModel.state.value
            assertEquals(SECOND_BOARD_ID, state.boardId)
            assertTrue(state.columnEditor.visible)
            assertEquals("New board draft", state.columnEditor.name)
        }

    @Test
    fun `configured column creation is one guarded write with all metadata`() =
        runTest(dispatcher) {
            val created = column(BOARD_ID, CREATED_COLUMN_ID).copy(columnName = "Review")
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Board"))
            coEvery { mutations.mutate(WORKSPACE_ID, any(), any()) } returns
                Outcome.Success(BoardColumnMutationResult(created.copy(maxTaskLimit = 4), "107"))
            val viewModel = newViewModel()
            viewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            viewModel.createColumn()
            viewModel.updateColumnName("Review")
            viewModel.updateColumnWipLimit("4")

            viewModel.saveColumn()
            settle()

            assertFalse(viewModel.state.value.columnEditor.visible)
            coVerify(exactly = 1) {
                mutations.mutate(
                    WORKSPACE_ID,
                    match {
                        it is BoardColumnMutation.Write &&
                            it.column.id == 0 &&
                            it.column.columnName == "Review" &&
                            it.column.maxTaskLimit == 4 &&
                            it.collectionVersion == "100"
                    },
                    requireNotNull(owner.value),
                )
            }
        }

    @Test
    fun `failed column deletion offers read recovery and never replays the write`() =
        runTest(dispatcher) {
            val failure = AppError.Network("Cloud unavailable")
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Board"))
            coEvery { mutations.mutate(WORKSPACE_ID, any(), any()) } returns Outcome.Failure(failure)
            val viewModel = newViewModel()
            viewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()

            viewModel.deleteColumn(COLUMN_ID)
            settle()

            assertSame(failure, viewModel.state.value.error)
            assertEquals(BoardRetryAction.Refresh, viewModel.state.value.retryAction)
            repeat(100) { viewModel.deleteColumn(COLUMN_ID) }
            settle()
            coVerify(exactly = 1) {
                mutations.mutate(WORKSPACE_ID, BoardColumnMutation.Remove(BOARD_ID, COLUMN_ID, true, "100"), requireNotNull(owner.value))
            }
        }

    @Test
    fun `column manager and draft restore on the same board without transient failure`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val failure = AppError.Network("Cloud unavailable")
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Board"))
            coEvery { mutations.mutate(WORKSPACE_ID, any(), any()) } returns Outcome.Failure(failure)
            val firstViewModel = newViewModel(savedState)
            firstViewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            firstViewModel.showColumns()
            firstViewModel.createColumn()
            settle()
            firstViewModel.updateColumnName("Review")
            firstViewModel.updateColumnWipLimit("4")
            firstViewModel.updateColumnCompleted(true)
            firstViewModel.saveColumn()
            settle()
            assertSame(failure, firstViewModel.state.value.columnEditor.error)
            firstViewModel.updateColumnName("Review revised")
            firstViewModel.updateColumnWipLimit("5")
            firstViewModel.updateColumnCompleted(false)
            assertSame(failure, firstViewModel.state.value.columnEditor.error)

            val restoredViewModel = newViewModel(savedState)
            restoredViewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()

            val state = restoredViewModel.state.value
            assertTrue(state.columnsVisible)
            assertTrue(state.columnEditor.visible)
            assertEquals("Review revised", state.columnEditor.name)
            assertEquals("5", state.columnEditor.wipLimit)
            assertFalse(state.columnEditor.completed)
            assertFalse(state.columnEditor.submitting)
            assertEquals(null, state.columnEditor.error)

            firstViewModel.clearError()
            assertEquals(null, firstViewModel.state.value.columnEditor.error)
            assertEquals("Review revised", firstViewModel.state.value.columnEditor.name)
            assertTrue(firstViewModel.state.value.columnEditor.visible)
        }

    @Test
    fun `restored column edit preserves draft and binds authoritative column`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val original = column(BOARD_ID, COLUMN_ID)
            val authoritative = original.copy(columnName = "Server column", maxTaskLimit = 7)
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns
                Outcome.Success(metadataFixture(BOARD_ID, "Board", columns = listOf(authoritative)))
            val firstViewModel = newViewModel(savedState)
            firstViewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            firstViewModel.showColumns()
            firstViewModel.editColumn(original)
            settle()
            firstViewModel.updateColumnName("Draft column")

            val restoredViewModel = newViewModel(savedState)
            restoredViewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()

            val editor = restoredViewModel.state.value.columnEditor
            assertTrue(editor.visible)
            assertEquals("Draft column", editor.name)
            assertEquals("Server column", editor.original?.columnName)
            assertEquals(7, editor.original?.maxTaskLimit)
        }

    @Test
    fun `column draft is cleared when a different board opens`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            coEvery { catalog.metadata(WORKSPACE_ID, any(), any()) } coAnswers {
                Outcome.Success(metadataFixture(secondArg(), "Board"))
            }
            val firstViewModel = newViewModel(savedState)
            firstViewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            firstViewModel.showColumns()
            firstViewModel.createColumn()
            settle()
            firstViewModel.updateColumnName("Board one draft")

            val otherBoardViewModel = newViewModel(savedState)
            otherBoardViewModel.open(WORKSPACE_ID, SECOND_BOARD_ID)
            settle()

            assertFalse(otherBoardViewModel.state.value.columnsVisible)
            assertFalse(otherBoardViewModel.state.value.columnEditor.visible)

            val returnedViewModel = newViewModel(savedState)
            returnedViewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            assertFalse(returnedViewModel.state.value.columnsVisible)
            assertFalse(returnedViewModel.state.value.columnEditor.visible)
        }

    @Test
    fun `successful column save clears draft while retaining manager route`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val created = column(BOARD_ID, CREATED_COLUMN_ID).copy(columnName = "Review")
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Board"))
            coEvery { mutations.mutate(WORKSPACE_ID, any(), any()) } returns Outcome.Success(BoardColumnMutationResult(created, "107"))
            val firstViewModel = newViewModel(savedState)
            firstViewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            firstViewModel.showColumns()
            firstViewModel.createColumn()
            settle()
            firstViewModel.updateColumnName("Review")
            firstViewModel.saveColumn()
            settle()

            assertTrue(firstViewModel.state.value.columnsVisible)
            assertFalse(firstViewModel.state.value.columnEditor.visible)

            val restoredViewModel = newViewModel(savedState)
            restoredViewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            assertTrue(restoredViewModel.state.value.columnsVisible)
            assertFalse(restoredViewModel.state.value.columnEditor.visible)
            coVerify(exactly = 1) { mutations.mutate(WORKSPACE_ID, any(), any()) }
        }

    @Test
    fun `column order remains local until save and then sends real neighbor intents`() =
        runTest(dispatcher) {
            val first = column(BOARD_ID, COLUMN_ID).copy(columnName = "Open", position = 0)
            val second = column(BOARD_ID, SECOND_COLUMN_ID).copy(columnName = "Review", position = 1)
            val third = column(BOARD_ID, THIRD_COLUMN_ID).copy(columnName = "Closed", position = 2)
            val reordered = listOf(second.copy(position = 0), first.copy(position = 1), third)
            var metadataCalls = 0
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } coAnswers {
                val rows = if (metadataCalls++ == 0) listOf(first, second, third) else reordered
                Outcome.Success(metadataFixture(BOARD_ID, "Board", columns = rows))
            }
            coEvery { mutations.mutate(WORKSPACE_ID, any(), any()) } coAnswers {
                source.version = "107"
                Outcome.Success(BoardColumnMutationResult(null, "107"))
            }
            val viewModel = newViewModel()
            viewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            viewModel.showColumns()

            settle()
            viewModel.moveColumn(COLUMN_ID, 1)

            assertEquals(listOf(SECOND_COLUMN_ID, COLUMN_ID, THIRD_COLUMN_ID), viewModel.state.value.columnManager.draftOrder)
            coVerify(exactly = 0) { mutations.mutate(any(), any(), any()) }

            viewModel.saveColumnOrder()
            settle()

            coVerify(exactly = 1) {
                mutations.mutate(
                    WORKSPACE_ID,
                    match {
                        it is BoardColumnMutation.Order &&
                            it.collectionVersion == "100" &&
                            it.moves.single().columnId == SECOND_COLUMN_ID &&
                            it.moves.single().beforeColumnId == COLUMN_ID &&
                            it.moves.single().afterColumnId == null
                    },
                    requireNotNull(owner.value),
                )
            }
            assertFalse(viewModel.state.value.columnsVisible)
            assertEquals(
                listOf(SECOND_COLUMN_ID, COLUMN_ID, THIRD_COLUMN_ID),
                viewModel.state.value.read.headers.items
                    .map { it.column }
                    ?.map { it.id },
            )
        }

    @Test
    fun `failed column order keeps manager draft open for retry`() =
        runTest(dispatcher) {
            val failure = AppError.Network("Cloud unavailable")
            val first = column(BOARD_ID, COLUMN_ID).copy(position = 0)
            val second = column(BOARD_ID, SECOND_COLUMN_ID).copy(position = 1)
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns
                Outcome.Success(metadataFixture(BOARD_ID, "Board", columns = listOf(first, second)))
            coEvery { mutations.mutate(WORKSPACE_ID, any(), any()) } returns
                Outcome.Failure(failure)
            val viewModel = newViewModel()
            viewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            viewModel.showColumns()
            settle()
            viewModel.moveColumn(COLUMN_ID, 1)

            viewModel.saveColumnOrder()
            settle()

            val manager = viewModel.state.value.columnManager
            assertTrue(viewModel.state.value.columnsVisible)
            assertEquals(listOf(SECOND_COLUMN_ID, COLUMN_ID), manager.draftOrder)
            assertSame(failure, manager.error)
            assertFalse(manager.saving)
            assertFalse(manager.canSave)
            viewModel.clearError()
            repeat(20) { viewModel.saveColumnOrder() }
            settle()
            assertFalse(viewModel.state.value.columnManager.canSave)
            coVerify(exactly = 1) { mutations.mutate(WORKSPACE_ID, any(), any()) }
        }

    @Test
    fun `task reorder saves staged order through existing neighbor contract`() =
        runTest(dispatcher) {
            val open = column(BOARD_ID, COLUMN_ID).copy(columnName = "Open")
            val first = task(MOVING_TASK_ID, "Open", 10)
            val second = task(ORIGINAL_TARGET_TASK_ID, "Open", 20)
            val third = task(INSERTED_TARGET_TASK_ID, "Open", 30)
            val initial = metadataFixture(BOARD_ID, "Board", columns = listOf(open), tasks = listOf(first, second, third))
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(initial)
            coEvery { moves.move(WORKSPACE_ID, any(), any()) } coAnswers {
                Outcome.Success(receipt(first, secondArg()))
            }
            val viewModel = newViewModel()
            viewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            coEvery { tasks.page(WORKSPACE_ID, any(), any()) } returns
                Outcome.Success(
                    BoardTaskSummaryPage(
                        CollectionPage(
                            listOf(first, second, third).map {
                                windowSummary(it.id).copy(boardId = BOARD_ID, category = "Open", positionKey = it.positionKey)
                            },
                            null,
                            "100",
                        ),
                        false,
                    ),
                )
            viewModel.showTaskReorder(COLUMN_ID)
            settle()
            viewModel.moveTaskInDraft(MOVING_TASK_ID, 1)

            viewModel.saveTaskOrder()
            settle()

            assertFalse(viewModel.state.value.taskReorder.visible)
            coVerify(exactly = 1) { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) }
            coVerify(exactly = 1) { columns.page(any(), any(), any(), any()) }
            coVerify(exactly = 1) {
                moves.move(
                    WORKSPACE_ID,
                    match { request ->
                        request.category == "Open" &&
                            request.afterTaskId == ORIGINAL_TARGET_TASK_ID &&
                            request.beforeTaskId == INSERTED_TARGET_TASK_ID &&
                            request.clientMoveId.isNotBlank() &&
                            request.effectiveColumnId == COLUMN_ID &&
                            request.collectionVersion == "100"
                    },
                    requireNotNull(owner.value),
                )
            }
        }

    @Test
    fun `initial unknown access keeps scoped draft sealed until the same account is validated`() =
        runTest(dispatcher) {
            val expectedOwner = requireNotNull(owner.value)
            val saved = SavedStateHandle()
            val scoped = BoardColumnSavedState(saved)
            scoped.bindOwner(expectedOwner)
            scoped.persist(
                WORKSPACE_ID,
                BOARD_ID,
                false,
                BoardColumnEditorState(visible = true, name = "Restored private input"),
                ColumnManagerUiState(),
                TaskReorderUiState(),
            )
            owner.value = null
            val viewModel = newViewModel(saved)
            runCurrent()
            assertFalse(viewModel.state.value.columnEditor.visible)
            assertEquals("Restored private input", scoped.restore(WORKSPACE_ID, BOARD_ID).editor.name)
            owner.value = expectedOwner
            runCurrent()
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Board"))
            viewModel.open(WORKSPACE_ID, BOARD_ID)
            settle()
            assertEquals("Restored private input", viewModel.state.value.columnEditor.name)
            assertTrue(viewModel.state.value.columnEditor.visible)
        }

    @Test
    fun `held column command blocks rapid writes drops and refresh fanout`() =
        runTest(dispatcher) {
            val held = CompletableDeferred<Outcome<BoardColumnMutationResult>>()
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Board"))
            coEvery { mutations.mutate(WORKSPACE_ID, any(), any()) } coAnswers { held.await() }
            val model = newViewModel()
            model.open(WORKSPACE_ID, BOARD_ID)
            settle()
            model.createColumn()
            model.updateColumnName("Review 2")
            model.saveColumn()
            runCurrent()
            repeat(100) {
                model.saveColumn()
                model.deleteColumn(COLUMN_ID)
                model.createColumn()
                model.editColumn(column(BOARD_ID, COLUMN_ID))
                model.showColumns()
                model.showTaskReorder(COLUMN_ID)
                model.refresh()
                model.drop(60, SECOND_COLUMN_ID)
            }
            runCurrent()
            assertTrue(model.state.value.columnMutationPending)
            assertEquals("Review 2", model.state.value.columnEditor.name)
            coVerify(exactly = 1) { mutations.mutate(any(), any(), any()) }
            coVerify(exactly = 1) { catalog.metadata(any(), any(), any()) }
            coVerify(exactly = 0) { moves.move(any(), any(), any()) }
            held.complete(Outcome.Success(BoardColumnMutationResult(column(BOARD_ID, CREATED_COLUMN_ID), "107")))
            settle()
            assertFalse(model.state.value.columnMutationPending)
            assertFalse(model.state.value.columnEditor.visible)
        }

    @Test
    fun `uncertain create cannot replay after refresh dismissal or scoped process restoration`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Board"))
            coEvery { mutations.mutate(any(), any(), any()) } returns Outcome.Failure(AppError.Network("Connection lost"))
            val model = newViewModel(saved)
            model.open(WORKSPACE_ID, BOARD_ID)
            settle()
            model.createColumn()
            model.updateColumnName("Unconfirmed column")
            model.saveColumn()
            settle()
            assertTrue(model.state.value.columnEditor.confirmationRequired)
            model.clearError()
            model.refresh()
            settle()
            repeat(100) { model.saveColumn() }
            val restored = newViewModel(saved)
            restored.open(WORKSPACE_ID, BOARD_ID)
            settle()
            assertTrue(restored.state.value.columnEditor.confirmationRequired)
            assertFalse(restored.state.value.columnEditor.canSubmit)
            repeat(100) { restored.saveColumn() }
            settle()
            coVerify(exactly = 1) { mutations.mutate(any(), any(), any()) }
        }

    @Test
    fun `denied column mutation clears private board and editor state`() =
        runTest(dispatcher) {
            coEvery { catalog.metadata(WORKSPACE_ID, BOARD_ID, any()) } returns Outcome.Success(metadataFixture(BOARD_ID, "Board"))
            coEvery { mutations.mutate(any(), any(), any()) } returns Outcome.Failure(AppError.Access("Workspace access revoked"))
            val model = newViewModel()
            model.open(WORKSPACE_ID, BOARD_ID)
            settle()
            model.editColumn(column(BOARD_ID, COLUMN_ID))
            model.saveColumn()
            settle()
            assertEquals(null, model.state.value.read.board)
            assertFalse(model.state.value.columnEditor.visible)
            assertFalse(model.state.value.columnMutationPending)
            coVerify(exactly = 1) { mutations.mutate(any(), any(), any()) }
        }

    private fun receipt(
        original: KanbanTask,
        intent: BoardTaskMove,
    ): MoveTaskResult {
        val task = original.copy(category = intent.category, positionKey = 15)
        return MoveTaskResult(
            task,
            listOf(TaskOrder(task.id, task.category, task.positionKey)),
            intent.clientMoveId,
            (intent.collectionVersion.toLong() + 7).toString(),
        )
    }

    private fun newViewModel(savedState: SavedStateHandle = SavedStateHandle()) =
        BoardViewModel(repository, savedState, columns, moves, tasks, mutations, catalog, source.tagSelection()).also(models::add)

    private fun metadataFixture(
        boardId: Int,
        name: String,
        columns: List<KanbanColumn> = BoardViewModelReadFixture.defaultColumns(boardId),
        tasks: List<KanbanTask> = emptyList(),
    ): Board {
        source.set(
            boardId,
            columns,
            tasks.map { task ->
                summaryTask(task.id, task.category, boardId, task.positionKey).copy(title = task.title, isArchived = task.isArchived)
            },
        )
        return Board(id = boardId, workspaceId = WORKSPACE_ID, name = name)
    }

    private fun kotlinx.coroutines.test.TestScope.settle() {
        advanceUntilIdle()
        models.filter { it.state.value.read.board != null && it.state.value.read.headers.loaded }.forEach { model ->
            model.setVisibleColumns(
                model.state.value.read.headers.items
                    .map { it.column.id }
                    .take(8)
                    .toSet(),
                model.state.value.read.generation,
            )
        }
        advanceUntilIdle()
    }

    private fun task(
        id: Int,
        category: String,
        position: Long,
    ) = KanbanTask(
        id = id,
        boardId = BOARD_ID,
        title = "Task $id",
        category = category,
        positionKey = position,
    )

    private fun column(
        boardId: Int,
        columnId: Int,
    ) = KanbanColumn(
        id = columnId,
        boardId = boardId,
        columnName = "Open",
        position = 0,
    )

    private companion object {
        const val WORKSPACE_ID = 1
        const val BOARD_ID = 10
        const val SECOND_BOARD_ID = 20
        const val COLUMN_ID = 30
        const val CREATED_COLUMN_ID = 55
        const val SECOND_COLUMN_ID = 31
        const val THIRD_COLUMN_ID = 32
        const val MOVING_TASK_ID = 60
        const val ORIGINAL_TARGET_TASK_ID = 61
        const val INSERTED_TARGET_TASK_ID = 62
    }
}
