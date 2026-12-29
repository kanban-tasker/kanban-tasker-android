package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BoardViewModelTaskOrderTest {
    private val dispatcher = StandardTestDispatcher()
    private val board = mockk<BoardRepository>()
    private val moves = mockk<BoardTaskMoveRepository>()
    private val source = BoardViewModelReadFixture()
    private val owner = source.collectionOwner
    private val sent = mutableListOf<BoardTaskMove>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { moves.collectionOwner } returns owner
        source.version = "200"
        source.set(2, listOf(KanbanColumn(3, 2, "Column 3", 0)), (1..3).map { summaryTask(it, "Column 3", 2) })
        source.set(4, listOf(KanbanColumn(3, 4, "Column 3", 0)))

        coEvery { moves.move(1, any(), any()) } coAnswers {
            val intent = secondArg<BoardTaskMove>()
            sent += intent
            Outcome.Success(source.commit(intent))
        }
    }

    @After
    fun tearDown() {
        coVerify(exactly = 0) { board.refreshBoard(any(), any()) }
        coVerify(exactly = 0) { board.snapshot(any(), any()) }
        coVerify(exactly = 0) { board.moveTask(any(), any(), any()) }
        Dispatchers.resetMain()
    }

    @Test
    fun `actual order save reuses summary and committed revisions without full baseline or final reads`() =
        runTest(dispatcher) {
            val model = model()
            openBounded(model, 2, setOf(3))
            model.showTaskReorder(3)
            advanceUntilIdle()
            model.moveTaskInDraft(3, -2)
            model.moveTaskInDraft(2, -1)
            model.saveTaskOrder()
            advanceUntilIdle()
            assertFalse(model.state.value.taskReorder.visible)
            assertEquals(listOf("200", "207"), sent.map { it.collectionVersion })
            assertTrue(sent.all { it.effectiveColumnId == 3 && (it.beforeTaskId != null || it.afterTaskId != null) })
            assertEquals(1, source.metadataReads.size)
            assertEquals(1, source.headerReads.size)
            assertEquals(2, source.taskReads.size)
            coVerify(exactly = 0) { board.snapshot(any(), any()) }
            coVerify(exactly = 0) { board.moveTask(any(), any(), any()) }
        }

    @Test
    fun `lost order response cannot be replayed by save and recovery only reads summaries`() =
        runTest(dispatcher) {
            val failure = AppError.Network("Response lost")
            coEvery { moves.move(1, any(), any()) } returns Outcome.Failure(failure)
            val model = model()
            openBounded(model, 2, setOf(3))
            model.showTaskReorder(3)
            advanceUntilIdle()
            model.moveTaskInDraft(1, 1)
            model.saveTaskOrder()
            advanceUntilIdle()
            assertSame(failure, model.state.value.taskReorder.error)
            assertFalse(model.state.value.taskReorder.canSave)
            repeat(100) { model.saveTaskOrder() }
            model.refreshTaskOrder()
            advanceUntilIdle()
            coVerify(exactly = 1) { moves.move(any(), any(), any()) }
            assertEquals(3, source.taskReads.size)
            assertEquals(1, source.metadataReads.size)
            assertTrue(model.state.value.taskReorder.canSave)
        }

    @Test
    fun `order write cooldown prevents refresh and repeat save storms`() =
        runTest(dispatcher) {
            val failure = AppError.RateLimited(60_000L)
            coEvery { moves.move(1, any(), any()) } returns Outcome.Failure(failure)
            val model = model()
            openBounded(model, 2, setOf(3))
            model.showTaskReorder(3)
            advanceUntilIdle()
            model.moveTaskInDraft(1, 1)
            model.saveTaskOrder()
            advanceUntilIdle()
            repeat(100) {
                model.saveTaskOrder()
                model.refreshTaskOrder()
            }
            advanceUntilIdle()
            coVerify(exactly = 1) { moves.move(any(), any(), any()) }
            assertEquals(2, source.taskReads.size)
            assertEquals(1, source.metadataReads.size)
            assertSame(failure, model.state.value.taskReorder.error)
        }

    @Test
    fun `held receipt cannot affect another board or its sheet`() =
        runTest(dispatcher) {
            val held = CompletableDeferred<Outcome<MoveTaskResult>>()
            coEvery { moves.move(any(), any(), any()) } coAnswers { withContext(NonCancellable) { held.await() } }
            val model = model()
            openBounded(model, 2, setOf(3))
            model.showTaskReorder(3)
            advanceUntilIdle()
            model.moveTaskInDraft(1, 1)
            model.saveTaskOrder()
            runCurrent()
            model.open(1, 4)
            runCurrent()
            val replacement = model.state.value.read.board
            held.complete(Outcome.Success(receipt(BoardTaskMove(2, 1, 3, "Column 3", "200", "old"))))
            advanceUntilIdle()
            assertSame(replacement, model.state.value.read.board)
            assertEquals(4, model.state.value.boardId)
            assertFalse(model.state.value.taskReorder.visible)
        }

    @Test
    fun `summary access denial releases the actual board and ordering draft`() =
        runTest(dispatcher) {
            val failure = AppError.Access("Access was revoked")
            source.taskFailure = failure
            val model = model()
            model.open(1, 2)
            advanceUntilIdle()
            model.showTaskReorder(3)
            advanceUntilIdle()
            assertNull(model.state.value.read.board)
            assertFalse(model.state.value.taskReorder.visible)
            assertSame(failure, model.state.value.error)
            coVerify(exactly = 0) { moves.move(any(), any(), any()) }
        }

    @Test
    fun `initial observer does not erase a scoped saved task-order draft`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            val scoped = BoardColumnSavedState(saved)
            scoped.bindOwner(owner.value)
            scoped.persist(
                1,
                2,
                false,
                BoardColumnEditorState(),
                ColumnManagerUiState(),
                TaskReorderUiState(columnId = 3, authoritativeTaskIds = listOf(1, 2, 3), draftTaskIds = listOf(2, 1, 3)),
            )
            val model = model(saved)
            openBounded(model, 2, setOf(3))
            assertTrue(model.state.value.taskReorder.canSave)
            assertEquals(listOf(2, 1, 3), model.state.value.taskReorder.draftTaskIds)
            assertEquals(1, source.taskReads.count { it.anchorTaskId == 1 })
        }

    private fun model(saved: SavedStateHandle = SavedStateHandle()) = source.model(board, moves, mockk(), saved)

    private fun receipt(intent: BoardTaskMove): MoveTaskResult = committedReceipt(intent)
}
