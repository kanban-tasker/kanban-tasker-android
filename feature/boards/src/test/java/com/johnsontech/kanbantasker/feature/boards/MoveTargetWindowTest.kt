package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MoveTargetWindowTest {
    private val source = BoardViewModelReadFixture()
    private val columns = (1..500).map { KanbanColumn(it, 10, "Column $it", it) }
    private val task = summaryTask(1, "Column 1")
    private val captured =
        BoardTaskWindowSelection(
            requireNotNull(source.collectionOwner.value),
            1,
            10,
            BoardColumnPageQuery(query = "not matching", archive = "active", sort = "title"),
        )

    private fun records(archived: Boolean = false) {
        source.set(
            columns = columns,
            tasks =
                listOf(task.copy(isArchived = archived)) +
                    (1001..2000).map { summaryTask(it, "Column 2") } + summaryTask(3000, "Column 2").copy(isArchived = true),
        )
    }

    @Test fun `filtered board cannot hide positions or archived source while target neighbors remain active`() =
        runTest {
            records(archived = true)
            val window = MoveTargetWindow(source, source, backgroundScope)
            window.open(captured, task.copy(isArchived = true), columns.first())
            runCurrent()
            window.select(2, window.state.value.generation)
            runCurrent()
            assertTrue(window.state.value.ready)
            assertEquals(1000, window.state.value.target.totalCount)
            assertEquals(
                1001,
                window.state.value.target.items
                    .first()
                    .id,
            )
            assertTrue(source.headerReads.all { it.query.isBlank() && it.archive == "all" && it.sort == "manual" })
            assertTrue(source.taskReads.all { it.query.isBlank() && it.sort == "manual" })
            assertTrue(source.taskReads.any { it.effectiveColumnId == 1 && it.archive == "all" && it.anchorTaskId == 1 })
            assertTrue(source.taskReads.last().archive == "active")
            val state = window.state.value
            val proof = window.proof(MoveTargetIntent(1, 2, 1001, null, state.generation, state.targetToken))
            assertNotNull(proof)
            assertTrue(requireNotNull(proof).placement.task.isArchived)
        }

    @Test fun `target positions reverse through a thousand tasks while retaining at most three hundred`() =
        runTest {
            records()
            val window = MoveTargetWindow(source, source, backgroundScope)
            window.open(captured, task, columns.first())
            runCurrent()
            window.select(2, window.state.value.generation)
            runCurrent()
            repeat(25) {
                val state = window.state.value
                window.viewport(
                    BoardTaskViewport(
                        state.target.items
                            .last()
                            .id,
                        0,
                    ),
                    state.targetToken,
                )
                window.readTasks(false, state.targetToken)
                runCurrent()
                assertTrue(window.state.value.target.items.size <= 300)
            }
            assertEquals(
                2000,
                window.state.value.target.items
                    .last()
                    .id,
            )
            repeat(25) {
                val state = window.state.value
                window.viewport(
                    BoardTaskViewport(
                        state.target.items
                            .first()
                            .id,
                        0,
                    ),
                    state.targetToken,
                )
                window.readTasks(true, state.targetToken)
                runCurrent()
                assertTrue(window.state.value.target.items.size <= 300)
            }
            assertEquals(
                1001,
                window.state.value.target.items
                    .first()
                    .id,
            )
            assertEquals(
                1,
                window.state.value.source.items
                    .single()
                    .id,
            )
            assertTrue(source.taskReads.any { it.beforeTaskId != null })
        }

    @Test fun `five hundred destination headers do not pin the source header in the picker`() =
        runTest {
            records()
            val window = MoveTargetWindow(source, source, backgroundScope)
            window.open(captured, task, columns.first())
            runCurrent()
            repeat(10) {
                window.readHeaders(false, window.state.value.generation)
                runCurrent()
            }
            assertEquals(
                500,
                window.state.value.headers.items
                    .last()
                    .column.id,
            )
            assertTrue(window.state.value.headers.items.size <= 100)
            assertTrue(
                window.state.value.headers.items
                    .none { it.column.id == 1 },
            )
            window.select(500, window.state.value.generation)
            runCurrent()
            assertTrue(window.state.value.ready)
            assertEquals(0, window.state.value.target.totalCount)
            val state = window.state.value
            assertNotNull(window.proof(MoveTargetIntent(1, 500, null, null, state.generation, state.targetToken)))
        }

    @Test fun `mixed revisions cannot become a move baseline until read recovery succeeds`() =
        runTest {
            records()
            val window = MoveTargetWindow(source, source, backgroundScope)
            window.open(captured, task, columns.first())
            runCurrent()
            source.version = "105"
            window.select(2, window.state.value.generation)
            runCurrent()
            val state = window.state.value
            assertFalse(state.ready)
            assertNull(window.proof(MoveTargetIntent(1, 2, 1001, null, state.generation, state.targetToken)))
            window.refresh(state.generation)
            runCurrent()
            assertTrue(window.state.value.ready)
            assertEquals("105", window.state.value.coherentVersion)
        }

    @Test fun `stale target callbacks cannot read or move a different selection`() =
        runTest {
            records()
            val window = MoveTargetWindow(source, source, backgroundScope)
            window.open(captured, task, columns.first())
            runCurrent()
            val old = window.state.value
            window.select(2, old.generation)
            runCurrent()
            val count = source.taskReads.size
            window.readTasks(false, old.targetToken)
            runCurrent()
            assertEquals(count, source.taskReads.size)
            assertNull(window.proof(MoveTargetIntent(1, 1, null, null, old.generation, old.targetToken)))
            source.collectionOwner.value = null
            runCurrent()
            assertFalse(window.state.value.active)
            assertTrue(
                window.state.value.source.items
                    .isEmpty(),
            )
            assertTrue(
                window.state.value.target.items
                    .isEmpty(),
            )
        }

    @Test fun `shared cooldown prevents selection or header reads from bypassing target throttling`() =
        runTest {
            records()
            var now = 0L
            val window = MoveTargetWindow(source, source, backgroundScope) { now }
            window.open(captured, task, columns.first())
            runCurrent()
            window.select(2, window.state.value.generation)
            runCurrent()
            source.taskFailure = AppError.RateLimited(5000, "Wait")
            window.readTasks(false, window.state.value.targetToken)
            runCurrent()
            val count = source.taskReads.size + source.headerReads.size
            repeat(100) {
                window.select(3, window.state.value.generation)
                window.readHeaders(false, window.state.value.generation)
                window.refresh(window.state.value.generation)
            }
            runCurrent()
            assertEquals(count, source.taskReads.size + source.headerReads.size)
            assertEquals(50, window.state.value.target.items.size)
            now = 5001
            source.taskFailure = null
            window.refresh(window.state.value.generation)
            runCurrent()
            assertTrue(window.state.value.ready)
            assertNull(window.state.value.error)
        }
}
