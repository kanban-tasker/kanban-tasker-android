package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskMoveRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BoardViewModelMoveTargetTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<BoardRepository>()
    private val moves = mockk<BoardTaskMoveRepository>()
    private val source = BoardViewModelReadFixture()
    private val sent = mutableListOf<BoardTaskMove>()

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { moves.collectionOwner } returns source.collectionOwner
        coEvery { moves.move(1, any(), any()) } coAnswers {
            val intent = secondArg<BoardTaskMove>()
            sent += intent
            Outcome.Success(source.commit(intent))
        }
    }

    @After fun tearDown() {
        coVerify(exactly = 0) { repository.refreshBoard(any(), any()) }
        coVerify(exactly = 0) { repository.snapshot(any(), any()) }
        coVerify(exactly = 0) { repository.moveTask(any(), any(), any()) }
        Dispatchers.resetMain()
    }

    private fun model() = source.model(repository, moves, mockk())

    @Test fun `filtered board moves before a hidden neighbor in column five hundred with bounded reads`() =
        runTest(dispatcher) {
            val columns = (1..500).map { KanbanColumn(it, 10, "Column $it", it) }
            source.set(
                columns = columns,
                tasks =
                    listOf(
                        summaryTask(1, "Column 1").copy(title = "Only source"),
                        summaryTask(2, "Column 500").copy(title = "Hidden neighbor"),
                    ),
            )
            val model = model()
            openBounded(model, visible = setOf(1))
            model.setSearch("Only source")
            model.setSort(BoardTaskSort.TITLE)
            advanceUntilIdle()
            model.setVisibleColumns(setOf(1), model.state.value.read.generation)
            advanceUntilIdle()
            model.showMoveTargets(1)
            advanceUntilIdle()
            repeat(10) {
                model.readMoveTargetHeaders(false, model.state.value.moveTarget.generation)
                advanceUntilIdle()
            }
            assertTrue(model.state.value.moveTarget.headers.items.size <= 100)
            assertFalse(
                model.state.value.moveTarget.headers.items
                    .any { it.column.id == 1 },
            )
            model.selectMoveTarget(500, model.state.value.moveTarget.generation)
            advanceUntilIdle()
            val picker = model.state.value.moveTarget
            assertTrue(picker.ready)
            assertEquals(listOf(2), picker.target.items.map { it.id })
            model.moveToTarget(MoveTargetIntent(1, 500, 2, null, picker.generation, picker.targetToken))
            advanceUntilIdle()
            assertEquals(1, sent.size)
            assertEquals(500, sent.single().effectiveColumnId)
            assertEquals("100", sent.single().collectionVersion)
            assertFalse(model.state.value.moveTarget.active)
            assertTrue(
                model.state.value.pendingTaskIds
                    .isEmpty(),
            )
            assertTrue(
                model.state.value
                    .rawTasks(1)
                    .isEmpty(),
            )
            assertTrue(model.state.value.read.headers.items.size <= 100)
            assertTrue(model.state.value.read.tasks.columns.size <= 8)
        }

    @Test fun `unverified empty destination and unknown neighbors never send a move`() =
        runTest(dispatcher) {
            source.set(tasks = listOf(summaryTask(1), summaryTask(2, "Review")))
            val model = model()
            openBounded(model)
            model.showMoveTargets(1)
            advanceUntilIdle()
            model.selectMoveTarget(31, model.state.value.moveTarget.generation)
            advanceUntilIdle()
            val picker = model.state.value.moveTarget
            assertTrue(picker.ready)
            model.moveToTarget(MoveTargetIntent(1, 31, null, null, picker.generation, picker.targetToken))
            model.moveToTarget(MoveTargetIntent(1, 31, 9999, null, picker.generation, picker.targetToken))
            advanceUntilIdle()
            coVerify(exactly = 0) { moves.move(any(), any(), any()) }
            assertTrue(model.state.value.moveTarget.ready)
        }

    @Test fun `archived source moves once and an uncertain response never replays the picker command`() =
        runTest(dispatcher) {
            source.set(tasks = listOf(summaryTask(1).copy(isArchived = true), summaryTask(2, "Review")))
            coEvery { moves.move(1, any(), any()) } coAnswers {
                sent += secondArg<BoardTaskMove>()
                Outcome.Failure(AppError.Network("Response lost"))
            }
            val model = model()
            openBounded(model)
            model.toggleArchived()
            advanceUntilIdle()
            model.setVisibleColumns(setOf(30, 31), model.state.value.read.generation)
            advanceUntilIdle()
            model.showMoveTargets(1)
            advanceUntilIdle()
            model.selectMoveTarget(31, model.state.value.moveTarget.generation)
            advanceUntilIdle()
            val picker = model.state.value.moveTarget
            assertTrue(picker.ready)
            val intent = MoveTargetIntent(1, 31, 2, null, picker.generation, picker.targetToken)
            repeat(20) { model.moveToTarget(intent) }
            advanceUntilIdle()
            assertEquals(1, sent.size)
            assertTrue(sent.single().isArchived)
            assertTrue(
                model.state.value.moveOverlays
                    .containsKey(1),
            )
            assertEquals(BoardRetryAction.Refresh, model.state.value.retryAction)
            repeat(20) { model.moveToTarget(intent) }
            advanceUntilIdle()
            assertEquals(1, sent.size)
        }
}
