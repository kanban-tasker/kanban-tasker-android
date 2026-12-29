package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardTaskWindowsTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val selection = BoardTaskWindowSelection(owner, 1, 2)

    @Test fun `layout bookmark outside the shared window reanchors only its owned column`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, setOf(3, 4))
            runCurrent()
            val token =
                windows.state.value.columns
                    .getValue(3)
                    .token
            val other =
                windows.state.value.columns
                    .getValue(4)
            repeat(9) {
                val rows =
                    windows.state.value.columns
                        .getValue(3)
                        .window.items
                windows.rememberViewport(3, token, BoardTaskViewport(rows.last().id - 10, 7))
                windows.more(3, token)
                runCurrent()
            }
            assertTrue(
                windows.state.value.columns
                    .getValue(3)
                    .window.items
                    .none { it.id == 20 },
            )
            windows.restoreViewport(3, token, BoardTaskViewport(20, 17))
            runCurrent()
            val restored =
                windows.state.value.columns
                    .getValue(3)
            assertNotEquals(token, restored.token)
            assertEquals(20, source.requests.last().anchorTaskId)
            assertEquals(BoardTaskViewport(20, 17), restored.initialViewport)
            assertEquals(
                20,
                restored.window.items
                    .first()
                    .id,
            )
            assertEquals(
                other,
                windows.state.value.columns
                    .getValue(4),
            )
            val reads = source.requests.size
            windows.restoreViewport(3, token, BoardTaskViewport(700, 0))
            windows.more(3, token)
            runCurrent()
            assertEquals(reads, source.requests.size)
            windows.dispose()
        }

    @Test fun `late old read cannot replace a newly restored layout window`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, setOf(3))
            runCurrent()
            val token =
                windows.state.value.columns
                    .getValue(3)
                    .token
            val held = CompletableDeferred<Unit>()
            source.hold = held
            windows.more(3, token)
            runCurrent()
            source.hold = null
            windows.restoreViewport(3, token, BoardTaskViewport(700, 13))
            runCurrent()
            val restored = windows.state.value
            held.complete(Unit)
            runCurrent()
            assertEquals(restored, windows.state.value)
            assertEquals(
                700,
                restored.columns
                    .getValue(3)
                    .window.items
                    .first()
                    .id,
            )
            windows.dispose()
        }

    @Test fun `returning to recent columns preserves loaded summaries and actor without rereading`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, setOf(3, 4))
            runCurrent()
            val original =
                windows.state.value.columns
                    .getValue(3)
            windows.rememberViewport(3, original.token, BoardTaskViewport(25, 13))
            windows.activate(selection, setOf(4, 5))
            runCurrent()
            assertEquals(setOf(3, 4, 5), windows.state.value.columns.keys)
            val requests = source.requests.size
            windows.activate(selection, setOf(3, 4))
            assertEquals(
                original,
                windows.state.value.columns
                    .getValue(3),
            )
            runCurrent()
            assertEquals(requests, source.requests.size)
            windows.dispose()
        }

    @Test fun `recent windows evict least recent hidden column within the existing budget`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, (1..8).toSet())
            runCurrent()
            val first =
                windows.state.value.columns
                    .getValue(1)
            windows.rememberViewport(1, first.token, BoardTaskViewport(25, 13))
            windows.activate(selection, setOf(1, 9))
            runCurrent()
            assertEquals(8, windows.state.value.columns.size)
            assertTrue(1 in windows.state.value.columns)
            assertTrue(2 !in windows.state.value.columns)
            windows.activate(selection, (10..17).toSet())
            runCurrent()
            windows.activate(selection, setOf(1))
            runCurrent()
            assertEquals(25, source.requests.last().anchorTaskId)
            assertNotEquals(
                first.token,
                windows.state.value.columns
                    .getValue(1)
                    .token,
            )
            assertEquals(8, windows.state.value.columns.size)
            windows.dispose()
        }

    @Test fun `late callbacks from released column cannot address a new actor with same column id`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, setOf(3))
            runCurrent()
            val old =
                windows.state.value.columns
                    .getValue(3)
                    .token
            windows.activate(selection, (10..17).toSet())
            windows.activate(selection, setOf(3))
            runCurrent()
            val requests = source.requests.size
            windows.more(3, old)
            windows.previous(3, old)
            windows.refresh(3, old)
            windows.rememberViewport(3, old, BoardTaskViewport(25, 9))
            runCurrent()
            assertEquals(requests, source.requests.size)
            windows.activate(selection, (10..17).toSet())
            windows.activate(selection, setOf(3))
            runCurrent()
            assertNull(source.requests.last().anchorTaskId)
            windows.dispose()
        }

    @Test fun `filter and access generation changes clear old bookmarks and fence held replies`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, setOf(3))
            runCurrent()
            val entry =
                windows.state.value.columns
                    .getValue(3)
            windows.rememberViewport(3, entry.token, BoardTaskViewport(25, 9))
            source.hold = CompletableDeferred()
            windows.more(3, entry.token)
            runCurrent()
            val changed =
                selection.copy(
                    filters = BoardColumnPageQuery(query = "search", archive = "all", sort = "title", timeZoneId = "America/New_York"),
                )
            windows.activate(changed, setOf(3))
            source.hold!!.complete(Unit)
            source.hold = null
            runCurrent()
            assertEquals("search", source.requests.last().query)
            assertEquals("all", source.requests.last().archive)
            assertEquals("title", source.requests.last().sort)
            assertEquals("America/New_York", source.requests.last().timeZoneId)
            assertNull(source.requests.last().anchorTaskId)
            assertEquals(
                50,
                windows.state.value.columns
                    .getValue(3)
                    .window.items.size,
            )
            source.collectionOwner.value = owner.copy(accessGeneration = 4)
            runCurrent()
            assertTrue(
                windows.state.value.columns
                    .isEmpty(),
            )
            windows.dispose()
        }

    @Test fun `explicit content denial in one column clears every column`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, setOf(3, 4))
            runCurrent()
            source.failure = AppError.FeatureDenied("fixture", feature = "cloud_sync")
            windows.more(
                3,
                windows.state.value.columns
                    .getValue(3)
                    .token,
            )
            runCurrent()
            assertTrue(
                windows.state.value.columns
                    .isEmpty(),
            )
            assertTrue(windows.state.value.error is AppError.FeatureDenied)
            windows.dispose()
        }

    @Test fun `oversized visibility is refused before mutating or reading any slot`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, setOf(3))
            runCurrent()
            val original = windows.state.value
            val requests = source.requests.size
            val result = runCatching { windows.activate(selection, (1..9).toSet()) }
            assertTrue(result.exceptionOrNull() is IllegalArgumentException)
            assertEquals(original, windows.state.value)
            assertEquals(requests, source.requests.size)
            windows.dispose()
        }

    @Test fun `bookmark LRU is bounded and never crosses board ownership`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            for (column in 1..40) {
                windows.activate(selection, setOf(column))
                runCurrent()
                windows.rememberViewport(
                    column,
                    windows.state.value.columns
                        .getValue(column)
                        .token,
                    BoardTaskViewport(25, 9),
                )
            }
            windows.activate(selection, setOf(1))
            runCurrent()
            assertNull(source.requests.last().anchorTaskId)
            windows.activate(selection, (41..48).toSet())
            runCurrent()
            windows.activate(selection, setOf(40))
            runCurrent()
            assertEquals(25, source.requests.last().anchorTaskId)
            windows.activate(selection.copy(boardId = 20), setOf(40))
            runCurrent()
            assertEquals(20, source.requests.last().boardId)
            assertNull(source.requests.last().anchorTaskId)
            windows.dispose()
        }

    @Test fun `eight large columns stay bounded and hidden columns perform no reads`() =
        runTest {
            val source = Source()
            val windows = BoardTaskWindows(source, backgroundScope)
            windows.activate(selection, (1..8).toSet())
            runCurrent()
            repeat(19) {
                for (column in 1..8) {
                    val entry =
                        windows.state.value.columns
                            .getValue(column)
                    val last =
                        entry.window.items
                            .last()
                            .id
                    windows.rememberViewport(column, entry.token, BoardTaskViewport(last - 10, 7))
                    windows.more(column, entry.token)
                }
                runCurrent()
                assertTrue(
                    windows.state.value.columns.values
                        .all { it.window.items.size <= 300 },
                )
                assertTrue(
                    windows.state.value.columns.values
                        .sumOf { it.window.items.size } <= 2400,
                )
            }
            assertTrue(
                windows.state.value.columns.values
                    .all {
                        it.window.items
                            .last()
                            .id == 1000
                    },
            )
            assertEquals(160, source.requests.size)
            assertTrue(source.requests.all { it.effectiveColumnId in 1..8 })
            windows.activate(selection, setOf(8))
            runCurrent()
            assertEquals(
                300,
                windows.state.value.columns
                    .getValue(8)
                    .window.items.size,
            )
            assertEquals(160, source.requests.size)
            windows.dispose()
        }

    private inner class Source : BoardTaskPageRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(owner)
        val requests = mutableListOf<BoardTaskPageQuery>()
        var failure: AppError? = null
        var hold: CompletableDeferred<Unit>? = null
        private val issued = mutableMapOf<String, Pair<BoardTaskPageQuery, Int>>()

        override suspend fun page(
            workspaceId: Int,
            query: BoardTaskPageQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<BoardTaskSummaryPage> {
            assertEquals(1, workspaceId)
            assertEquals(owner, expectedOwner)
            requests.add(query)
            hold?.let { withContext(NonCancellable) { it.await() } }
            failure?.let {
                failure = null
                return Outcome.Failure(it)
            }
            val continued = query.cursor?.let { requireNotNull(issued[it]) }
            continued?.let {
                assertEquals(it.first.effectiveColumnId, query.effectiveColumnId)
                assertEquals(it.first.anchorTaskId, query.anchorTaskId)
            }
            val start = continued?.second ?: query.anchorTaskId ?: 1
            val end = minOf(start + 50, 1001)
            val next = if (end <= 1000) "opaque-${issued.size}".also { issued[it] = query to end } else null
            return Outcome.Success(
                BoardTaskSummaryPage(
                    CollectionPage((start until end).map { windowSummary(it, query.effectiveColumnId) }, next, "v1", 1000),
                    query.anchorTaskId != null,
                ),
            )
        }
    }
}
