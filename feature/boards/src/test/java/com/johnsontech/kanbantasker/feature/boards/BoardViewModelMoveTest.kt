package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
class BoardViewModelMoveTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<BoardRepository>()
    private val moves = mockk<BoardTaskMoveRepository>()
    private val source = BoardViewModelReadFixture()
    private val sent = mutableListOf<BoardTaskMove>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { moves.collectionOwner } returns source.collectionOwner
        source.set(tasks = listOf(summaryTask(60, position = 10)))
        coEvery { moves.move(1, any(), any()) } coAnswers {
            val intent = secondArg<BoardTaskMove>()
            sent += intent
            Outcome.Success(source.commit(intent))
        }
    }

    @After
    fun tearDown() {
        coVerify(exactly = 0) { repository.refreshBoard(any(), any()) }
        coVerify(exactly = 0) { repository.snapshot(any(), any()) }
        coVerify(exactly = 0) { repository.moveTask(any(), any(), any()) }
        Dispatchers.resetMain()
    }

    private fun model() = source.model(repository, moves, mockk())

    @Test
    fun `confirmed rebalance refreshes bounded reads without repeating the write or losing placement`() =
        runTest(dispatcher) {
            coEvery { moves.move(1, any(), any()) } coAnswers {
                val intent = secondArg<BoardTaskMove>()
                sent += intent
                Outcome.Success(source.commit(intent).copy(requiresColumnRefresh = true))
            }
            val model = model()
            openBounded(model)
            model.drop(60, 31)
            advanceUntilIdle()

            assertEquals(
                listOf(60),
                model.state.value
                    .presentedTasks(31)
                    .map { it.id },
            )
            assertTrue(
                model.state.value
                    .presentedTasks(30)
                    .isEmpty(),
            )
            assertEquals("107", model.state.value.read.headers.collectionVersion)
            assertEquals(2, source.metadataReads.size)
            assertEquals(2, source.headerReads.size)
            assertEquals(4, source.taskReads.size)
            assertTrue(
                model.state.value.pendingTaskIds
                    .isEmpty(),
            )
            assertNull(model.state.value.error)
            coVerify(exactly = 1) { moves.move(any(), any(), any()) }
        }

    @Test
    fun `rejected move recovery only reads and never replays an old index`() =
        runTest(dispatcher) {
            coEvery { moves.move(1, any(), any()) } returns Outcome.Failure(AppError.Conflict("Move rejected"))
            val model = model()
            openBounded(model)
            model.drop(60, 31)
            advanceUntilIdle()
            assertEquals(
                listOf(60),
                model.state.value
                    .presentedTasks(30)
                    .map { it.id },
            )
            assertTrue(
                model.state.value
                    .presentedTasks(31)
                    .isEmpty(),
            )
            assertEquals(BoardRetryAction.Refresh, model.state.value.retryAction)
            assertEquals(1, source.metadataReads.size)
            model.refresh()
            advanceUntilIdle()
            assertEquals(2, source.metadataReads.size)
            coVerify(exactly = 1) { moves.move(any(), any(), any()) }
        }

    @Test
    fun `six hundred confirmed drops reuse actual revisions without full board refresh or Room republish`() =
        runTest(dispatcher) {
            val unchanged = summaryTask(61, "Review", position = 200)
            source.set(tasks = listOf(summaryTask(60, position = 10), unchanged))
            val model = model()
            openBounded(model)
            repeat(600) { index ->
                val target = if (index % 2 == 0) 31 else 30
                model.drop(60, target, before = if (target == 31) 61 else null)
                advanceUntilIdle()
                assertEquals((100L + (index + 1) * 7).toString(), model.state.value.read.headers.collectionVersion)
                assertEquals(
                    target,
                    model.state.value.read.tasks.columns.entries
                        .single { (_, actor) ->
                            actor.window.items.any { it.id == 60 }
                        }.key,
                )
                assertSame(
                    unchanged,
                    model.state.value
                        .rawTasks(31)
                        .single { it.id == 61 },
                )
                assertTrue(
                    model.state.value.pendingTaskIds
                        .isEmpty(),
                )
                assertNull(model.state.value.error)
            }
            assertEquals(600, sent.size)
            assertEquals((0 until 600).map { (100L + it * 7).toString() }, sent.map { it.collectionVersion })
            assertEquals(1, source.metadataReads.size)
            assertEquals(1, source.headerReads.size)
            assertEquals(2, source.taskReads.size)
        }

    @Test
    fun `lost response keeps dropped placement until explicit read recovery without another write`() =
        runTest(dispatcher) {
            coEvery { moves.move(1, any(), any()) } returns Outcome.Failure(AppError.Network("Response lost"))
            val model = model()
            openBounded(model)
            model.drop(60, 31)
            advanceUntilIdle()
            assertEquals(
                listOf(60),
                model.state.value
                    .presentedTasks(31)
                    .map { it.id },
            )
            assertTrue(
                model.state.value
                    .presentedTasks(30)
                    .isEmpty(),
            )
            assertEquals(BoardRetryAction.Refresh, model.state.value.retryAction)
            assertTrue(
                model.state.value.pendingTaskIds
                    .isEmpty(),
            )
            assertEquals(1, source.metadataReads.size)
            model.refresh()
            advanceUntilIdle()
            assertEquals(
                listOf(60),
                model.state.value
                    .presentedTasks(30)
                    .map { it.id },
            )
            assertTrue(
                model.state.value
                    .presentedTasks(31)
                    .isEmpty(),
            )
            coVerify(exactly = 1) { moves.move(any(), any(), any()) }
        }

    @Test
    fun `rapid distinct moves serialize guarded writes and pending sets remain immutable`() =
        runTest(dispatcher) {
            source.set(tasks = (1..20).map { summaryTask(it) })
            val gate = CompletableDeferred<Unit>()
            coEvery { moves.move(1, any(), any()) } coAnswers {
                val intent = secondArg<BoardTaskMove>()
                sent += intent
                if (sent.size == 1) gate.await()
                assertEquals((100L + (sent.size - 1) * 7).toString(), intent.collectionVersion)
                Outcome.Success(source.commit(intent))
            }
            val model = model()
            openBounded(model)
            model.drop(1, 31)
            val firstPending = model.state.value.pendingTaskIds
            runCurrent()
            (2..20).forEach { model.drop(it, 31) }
            runCurrent()
            assertEquals(setOf(1), firstPending)
            assertEquals(20, model.state.value.pendingTaskIds.size)
            assertEquals(
                20,
                model.state.value
                    .presentedTasks(31)
                    .size,
            )
            assertEquals(1, sent.size)
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(20, sent.size)
            assertTrue(
                model.state.value.pendingTaskIds
                    .isEmpty(),
            )
            assertEquals(
                20,
                model.state.value
                    .rawTasks(31)
                    .size,
            )
            assertEquals(1, source.metadataReads.size)
            assertEquals(1, source.headerReads.size)
            assertEquals(2, source.taskReads.size)
        }

    @Test
    fun `held move from old board cannot publish into new board`() =
        runTest(dispatcher) {
            source.set(boardId = 20, tasks = listOf(summaryTask(60, boardId = 20)))
            val held = CompletableDeferred<Outcome<MoveTaskResult>>()
            var captured: BoardTaskMove? = null
            coEvery { moves.move(1, any(), any()) } coAnswers {
                captured = secondArg()
                withContext(NonCancellable) { held.await() }
            }
            val model = model()
            openBounded(model)
            model.drop(60, 31)
            runCurrent()
            openBounded(model, 20)
            held.complete(Outcome.Success(committedReceipt(requireNotNull(captured))))
            advanceUntilIdle()
            assertEquals(
                20,
                model.state.value.read.board
                    ?.id,
            )
            assertEquals(
                listOf(60),
                model.state.value
                    .rawTasks(30)
                    .map { it.id },
            )
            assertTrue(
                model.state.value
                    .rawTasks(31)
                    .isEmpty(),
            )
            assertTrue(
                model.state.value.pendingTaskIds
                    .isEmpty(),
            )
            assertNull(model.state.value.error)
        }

    @Test
    fun `owner replacement releases protected board and rejects late receipt without replacement reads`() =
        runTest(dispatcher) {
            val held = CompletableDeferred<Outcome<MoveTaskResult>>()
            var captured: BoardTaskMove? = null
            coEvery { moves.move(1, any(), any()) } coAnswers {
                captured = secondArg()
                withContext(NonCancellable) { held.await() }
            }
            val model = model()
            openBounded(model)
            model.editColumn(
                model.state.value.read.headers.items
                    .first()
                    .column,
            )
            model.drop(60, 31)
            runCurrent()
            source.collectionOwner.value = requireNotNull(source.collectionOwner.value).copy(accessGeneration = 2)
            runCurrent()
            assertNull(model.state.value.read.board)
            assertFalse(model.state.value.columnEditor.visible)
            held.complete(Outcome.Success(committedReceipt(requireNotNull(captured))))
            advanceUntilIdle()
            assertNull(model.state.value.read.board)
            assertTrue(
                model.state.value.pendingTaskIds
                    .isEmpty(),
            )
            assertEquals(1, source.metadataReads.size)
            assertEquals(1, source.headerReads.size)
            model.refresh()
            advanceUntilIdle()
            assertEquals(
                10,
                model.state.value.read.board
                    ?.id,
            )
            assertEquals(2, source.metadataReads.size)
        }

    @Test
    fun `revision read failure cannot fall back to unguarded writes`() =
        runTest(dispatcher) {
            source.headerFailure = AppError.RateLimited(1000)
            val model = model()
            model.open(1, 10)
            advanceUntilIdle()
            model.drop(60, 31)
            advanceUntilIdle()
            assertTrue(
                model.state.value.read.tasks.columns
                    .isEmpty(),
            )
            assertTrue(model.state.value.error is AppError.RateLimited)
            coVerify(exactly = 0) { moves.move(any(), any(), any()) }
        }

    @Test
    fun `pending queue is bounded and a cooldown stops unsent writes without a read storm`() =
        runTest(dispatcher) {
            source.set(tasks = (1..40).map { summaryTask(it) })
            val held = CompletableDeferred<Outcome<MoveTaskResult>>()
            coEvery { moves.move(1, any(), any()) } coAnswers { held.await() }
            val model = model()
            openBounded(model)
            (1..40).forEach { model.drop(it, 31) }
            runCurrent()
            assertEquals(32, model.state.value.pendingTaskIds.size)
            assertEquals(
                32,
                model.state.value
                    .presentedTasks(31)
                    .size,
            )
            val cooldown = AppError.RateLimited(1000)
            held.complete(Outcome.Failure(cooldown))
            advanceUntilIdle()
            assertTrue(
                model.state.value.pendingTaskIds
                    .isEmpty(),
            )
            assertEquals(
                40,
                model.state.value
                    .presentedTasks(30)
                    .size,
            )
            assertSame(cooldown, model.state.value.error)
            model.drop(1, 31)
            advanceUntilIdle()
            assertSame(cooldown, model.state.value.error)
            coVerify(exactly = 1) { moves.move(any(), any(), any()) }
            assertEquals(1, source.metadataReads.size)
            assertEquals(1, source.headerReads.size)
            assertEquals(2, source.taskReads.size)
        }

    @Test
    fun `revision access denial never publishes protected read even to immediate collectors`() =
        runTest(dispatcher) {
            val denial = AppError.Access("Cloud access denied")
            source.headerFailure = denial
            val model = model()
            val published = mutableListOf<Int>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                model.state.collect { state -> state.read.board?.let { published += it.id } }
            }
            model.open(1, 10)
            advanceUntilIdle()
            assertTrue(published.isEmpty())
            assertNull(model.state.value.read.board)
            assertSame(denial, model.state.value.error)
            assertFalse(model.state.value.loading)
            coVerify(exactly = 0) { moves.move(any(), any(), any()) }
        }

    @Test
    fun `returning to the same board reads editor changes instead of relying on old Room observation`() =
        runTest(dispatcher) {
            val model = model()
            openBounded(model)
            source.setTasks(10, listOf(summaryTask(60).copy(title = "Saved in task editor")))
            model.open(1, 10)
            advanceUntilIdle()
            assertEquals(
                "Saved in task editor",
                model.state.value
                    .rawTasks(30)
                    .single()
                    .title,
            )
            assertEquals(2, source.metadataReads.size)
        }

    @Test
    fun `moving an archived card preserves archive status and uses the guarded endpoint`() =
        runTest(dispatcher) {
            source.set(tasks = listOf(summaryTask(60).copy(isArchived = true)))
            val model = model()
            openBounded(model)
            model.toggleArchived()
            advanceUntilIdle()
            model.setVisibleColumns(setOf(30, 31), model.state.value.read.generation)
            advanceUntilIdle()
            model.drop(60, 31)
            advanceUntilIdle()
            assertTrue(sent.single().isArchived)
            assertEquals(
                "Review",
                model.state.value
                    .presentedTasks(31)
                    .single()
                    .category,
            )
            assertTrue(
                model.state.value
                    .presentedTasks(31)
                    .single()
                    .isArchived,
            )
            assertNull(model.state.value.error)
            coVerify(exactly = 1) { moves.move(any(), any(), any()) }
        }
}
