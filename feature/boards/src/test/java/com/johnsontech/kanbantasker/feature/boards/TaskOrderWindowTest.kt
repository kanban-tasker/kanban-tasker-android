package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskOrderWindowTest {
    @Test
    fun `clean order browses a thousand summaries both ways with at most three hundred retained`() =
        runTest {
            val fixture = Fixture(this)
            fixture.open()
            runCurrent()
            repeat(16) {
                fixture.actor.viewport(
                    BoardTaskViewport(
                        fixture.actor.state.value.window.items
                            .last()
                            .id,
                        0,
                    ),
                )
                fixture.actor.read(false)
                runCurrent()
                assertTrue(fixture.actor.state.value.window.items.size <= 300)
                assertFalse(fixture.actor.state.value.dirty)
            }
            assertTrue(
                fixture.actor.state.value.window.items
                    .last()
                    .id >= 800,
            )
            repeat(16) {
                fixture.actor.viewport(
                    BoardTaskViewport(
                        fixture.actor.state.value.window.items
                            .first()
                            .id,
                        0,
                    ),
                )
                fixture.actor.read(true)
                runCurrent()
                assertTrue(fixture.actor.state.value.window.items.size <= 300)
                assertFalse(fixture.actor.state.value.dirty)
            }
            assertEquals(
                1,
                fixture.actor.state.value.window.items
                    .first()
                    .id,
            )
            assertTrue(fixture.requests.any { it.beforeTaskId != null })
        }

    @Test
    fun `dirty order stays pinned and an uncertain save only enables read recovery`() =
        runTest {
            val fixture = Fixture(this)
            fixture.open()
            runCurrent()
            fixture.actor.move(1, 1)
            repeat(100) {
                fixture.actor.read(false)
                fixture.actor.read(true)
            }
            runCurrent()
            assertEquals(1, fixture.requests.size)
            assertEquals(
                listOf(2, 1, 3),
                fixture.actor.state.value.draftTaskIds
                    .take(3),
            )
            assertNotNull(fixture.actor.beginSave())
            assertNull(fixture.actor.beginSave())
            fixture.actor.fail(AppError.Network("The response was lost"))
            assertFalse(fixture.actor.state.value.canSave)
            assertTrue(fixture.actor.state.value.dirty)
            fixture.actor.refresh()
            runCurrent()
            assertEquals(2, fixture.requests.size)
            assertTrue(fixture.actor.state.value.canSave)
            assertEquals(
                listOf(2, 1, 3),
                fixture.actor.state.value.draftTaskIds
                    .take(3),
            )
        }

    @Test
    fun `write cooldown also gates public read callbacks without any retry storm`() =
        runTest {
            val fixture = Fixture(this)
            fixture.open()
            runCurrent()
            fixture.actor.move(1, 1)
            fixture.actor.beginSave()
            fixture.actor.fail(AppError.RateLimited(60_000L, "Wait"))
            repeat(100) {
                fixture.actor.refresh()
                fixture.actor.read(false)
            }
            runCurrent()
            assertEquals(1, fixture.requests.size)
            assertFalse(fixture.actor.state.value.canSave)
        }

    @Test
    fun `scoped saved draft restores at most six coherent pages without a snapshot`() =
        runTest {
            val fixture = Fixture(this)
            val order = (101..400).toList()
            fixture.open(TaskReorderUiState(columnId = 3, authoritativeTaskIds = order, draftTaskIds = order.reversed()))
            runCurrent()
            assertEquals(6, fixture.requests.size)
            assertEquals(101, fixture.requests.first().anchorTaskId)
            assertEquals(order.reversed(), fixture.actor.state.value.draftTaskIds)
            assertTrue(fixture.actor.state.value.canSave)
            assertEquals(300, fixture.actor.state.value.window.items.size)
        }

    @Test
    fun `missing saved identity stops bounded restoration and does not silently discard the draft`() =
        runTest {
            val fixture = Fixture(this)
            val order = (101..399).toList() + 900
            fixture.open(TaskReorderUiState(columnId = 3, authoritativeTaskIds = order, draftTaskIds = order.reversed()))
            runCurrent()
            assertEquals(6, fixture.requests.size)
            assertEquals(order.reversed(), fixture.actor.state.value.draftTaskIds)
            assertFalse(fixture.actor.state.value.canSave)
            assertNotNull(fixture.actor.state.value.error)
            assertEquals(300, fixture.actor.state.value.window.items.size)
        }

    private class Fixture(
        scope: TestScope,
    ) {
        val owner = CollectionOwner("local", 5, 1, 1)
        val requests = mutableListOf<BoardTaskPageQuery>()
        val reader = mockk<BoardTaskPageRepository>()
        val actor: TaskOrderWindow

        init {
            every { reader.collectionOwner } returns MutableStateFlow(owner)
            coEvery { reader.page(1, any(), owner) } coAnswers {
                val query = secondArg<BoardTaskPageQuery>()
                requests += query
                val start =
                    when {
                        query.beforeTaskId != null -> (requireNotNull(query.beforeTaskId) - 50).coerceAtLeast(1)
                        query.cursor != null -> requireNotNull(query.cursor).toInt()
                        else -> query.anchorTaskId ?: 1
                    }
                val end = minOf(1000, start + 49, query.beforeTaskId?.minus(1) ?: 1000)
                Outcome.Success(
                    BoardTaskSummaryPage(
                        CollectionPage(
                            (start..end).map(::windowSummary),
                            if (end < 1000) (end + 1).toString() else null,
                            "100",
                            1000,
                        ),
                        start > 1,
                    ),
                )
            }
            actor = TaskOrderWindow(reader, scope.backgroundScope)
        }

        fun open(restored: TaskReorderUiState = TaskReorderUiState()) =
            actor.open(owner, 1, 2, KanbanColumn(id = 3, boardId = 2, columnName = "Column 3", position = 0), restored)
    }
}
