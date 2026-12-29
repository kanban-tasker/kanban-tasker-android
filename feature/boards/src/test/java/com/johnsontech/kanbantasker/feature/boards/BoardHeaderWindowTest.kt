package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardColumnSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardHeaderWindowTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val selection = BoardHeaderSelection(owner, 1, 2)

    @Test fun `one thousand tied-position headers traverse both directions within one hundred summaries`() =
        runTest {
            val source = Source()
            val window = open(source)
            forward(window)
            assertEquals(
                1000,
                window.state.value.items
                    .last()
                    .column.id,
            )
            while (window.state.value.items
                    .first()
                    .column.id > 1
            ) {
                window.rememberViewport(
                    window.state.value.items
                        .first()
                        .column.id + 8,
                    13,
                )
                window.read(true)
                runCurrent()
                assertTrue(window.state.value.items.size <= 100)
                assertNull(window.state.value.error)
            }
            assertFalse(window.state.value.hasEarlier)
            forward(window)
            assertEquals(
                1000,
                window.state.value.items
                    .last()
                    .column.id,
            )
            assertTrue(source.requests.any { it.beforeColumnId != null })
            assertTrue(source.requests.any { it.anchorColumnId != null })
            assertTrue(source.requests.all { it.cursor == null || it.cursor in source.issued })
            assertEquals(1000L, window.state.value.totalCount)
            assertEquals(5000L, window.state.value.matchedTaskCount)
            window.close()
        }

    @Test fun `pinned header prevents eviction without removing viewport or issuing read loops`() =
        runTest {
            val source = Source()
            val window = open(source)
            window.read(false)
            runCurrent()
            window.rememberViewport(92, 19)
            window.pin(setOf(1))
            window.read(false)
            runCurrent()
            assertEquals(
                (1..100).toList(),
                window.state.value.items
                    .map { it.column.id },
            )
            assertNull(window.state.value.error)
            window.pin(emptySet())
            window.read(false)
            runCurrent()
            assertEquals("issued:100", source.requests.last().cursor)
            assertNull(source.requests.last().anchorColumnId)
            assertEquals(
                (51..150).toList(),
                window.state.value.items
                    .map { it.column.id },
            )
            assertTrue(
                window.state.value.items
                    .any { it.column.id == 92 },
            )
            window.close()
        }

    @Test fun `coherent revision recovery publishes once and needs at most two real reads`() =
        runTest {
            val source = Source()
            val window = open(source)
            window.read(false)
            runCurrent()
            window.rememberViewport(75, 23)
            window.pin(setOf(80))
            source.version = "2"
            val before = source.requests.size
            window.read(false)
            runCurrent()
            assertEquals(before + 3, source.requests.size)
            assertEquals("2", window.state.value.collectionVersion)
            assertEquals(
                (1..100).toList(),
                window.state.value.items
                    .map { it.column.id },
            )
            assertNull(window.state.value.error)
            assertTrue(source.requests.takeLast(2).all { it.anchorColumnId == 1 })
            window.close()
        }

    @Test fun `rate limit stops both read directions and retry until monotonic deadline`() =
        runTest {
            val source = Source()
            var now = 100L
            val window = open(source) { now }
            source.failure = AppError.RateLimited(1000)
            window.read(false)
            runCurrent()
            val before = source.requests.size
            repeat(100) {
                window.read(false)
                window.read(true)
                window.refresh()
            }
            runCurrent()
            assertEquals(before, source.requests.size)
            assertEquals(50, window.state.value.items.size)
            now = 1100
            source.failure = null
            window.refresh()
            runCurrent()
            assertNull(window.state.value.error)
            window.close()
        }

    @Test fun `old noncancellable header response cannot return across board selection or access change`() =
        runTest {
            val source = Source()
            val window = open(source)
            val held = CompletableDeferred<Unit>()
            source.hold = held
            window.read(false)
            runCurrent()
            window.open(selection.copy(boardId = 3))
            runCurrent()
            held.complete(Unit)
            runCurrent()
            assertTrue(
                window.state.value.items
                    .all { it.column.boardId == 3 },
            )
            source.collectionOwner.value = owner.copy(accessGeneration = 4)
            runCurrent()
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            window.close()
        }

    @Test fun `read denial clears headers while malformed direction preserves the previous window`() =
        runTest {
            val source = Source()
            val window = open(source)
            source.malformed = true
            window.read(false)
            runCurrent()
            assertTrue(window.state.value.error is AppError.Conflict)
            assertEquals(50, window.state.value.items.size)
            source.malformed = false
            source.failure = AppError.FeatureDenied("Cloud access unavailable")
            window.refresh()
            runCurrent()
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            assertTrue(window.state.value.error is AppError.FeatureDenied)
            window.close()
        }

    private fun TestScope.open(
        source: Source,
        now: () -> Long = { 0L },
    ): BoardHeaderWindow {
        val window = BoardHeaderWindow(source, backgroundScope, now)
        window.open(selection)
        runCurrent()
        return window
    }

    private fun TestScope.forward(window: BoardHeaderWindow) {
        var reads = 0
        while (window.state.value.hasMore) {
            check(++reads <= 40)
            window.rememberViewport(
                window.state.value.items
                    .last()
                    .column.id - 8,
                7,
            )
            window.read(false)
            runCurrent()
            assertTrue(window.state.value.items.size <= 100)
            assertNull(window.state.value.error)
        }
    }

    private inner class Source : BoardColumnPageRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(owner)
        val requests = mutableListOf<BoardColumnPageQuery>()
        val issued = mutableSetOf<String>()
        var version = "1"
        var failure: AppError? = null
        var hold: CompletableDeferred<Unit>? = null
        var malformed = false

        override suspend fun page(
            workspaceId: Int,
            boardId: Int,
            query: BoardColumnPageQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<BoardColumnSummaryPage> {
            requests.add(query)
            val result = failure?.let { Outcome.Failure(it) } ?: buildPage(boardId, query)
            val wait = hold
            hold = null
            if (wait != null) withContext(NonCancellable) { wait.await() }
            return result
        }

        private fun buildPage(
            boardId: Int,
            query: BoardColumnPageQuery,
        ): Outcome.Success<BoardColumnSummaryPage> {
            val rows = (1..1000).map { id -> BoardColumnSummary(KanbanColumn(id, boardId, "Column $id", id / 2), 5, "Column 1") }
            val remaining = select(rows, query)
            val selected = remaining.take(50)
            val next =
                selected
                    .lastOrNull()
                    ?.column
                    ?.id
                    ?.takeIf { remaining.size > 50 }
                    ?.let { "issued:$it" }
            next?.let(issued::add)
            val shown = if (query.beforeColumnId != null) selected.reversed() else selected
            return Outcome.Success(
                BoardColumnSummaryPage(
                    CollectionPage(if (malformed) rows.take(50) else shown, next, version, if (query.cursor == null) 1000 else null),
                    if (query.cursor == null) 5000 else null,
                    query.anchorColumnId != null || query.beforeColumnId != null,
                ),
            )
        }

        private fun select(
            rows: List<BoardColumnSummary>,
            query: BoardColumnPageQuery,
        ): List<BoardColumnSummary> {
            val after = query.cursor?.substringAfter(':')?.toInt()
            val before = query.beforeColumnId
            return if (before != null) {
                rows.filter { it.column.id < (after ?: before) }.reversed()
            } else {
                rows.filter { it.column.id > (after ?: 0) && it.column.id >= (query.anchorColumnId ?: 1) }
            }
        }
    }
}
