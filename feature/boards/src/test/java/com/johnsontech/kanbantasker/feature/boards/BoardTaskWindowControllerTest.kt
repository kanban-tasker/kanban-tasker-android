package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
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
class BoardTaskWindowControllerTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val query = BoardTaskPageQuery(2, 3)

    @Test fun `head insertions preserve the visible task and pins near a full window boundary`() =
        runTest {
            val source = Source(300)
            val window = open(source)
            repeat(5) {
                window.more()
                runCurrent()
            }
            window.rememberViewport(298, 19)
            window.pin(setOf(290, 300))
            source.prepend((10001..10005).toList())
            window.refresh()
            runCurrent()
            assertNull(window.state.value.error)
            assertEquals(BoardTaskViewport(298, 19), window.state.value.restore)
            assertTrue(
                window.state.value.items
                    .map { it.id }
                    .containsAll(listOf(290, 298, 300)),
            )
            assertTrue(window.state.value.hasEarlier)
            assertTrue(window.state.value.items.size <= 300)
            assertTrue(source.requests.any { it.anchorTaskId == 290 })
            window.dispose()
        }

    @Test fun `refresh refuses to evict protected tasks when new rows separate them beyond the bound`() =
        runTest {
            val source = Source(300)
            val window = open(source)
            repeat(5) {
                window.more()
                runCurrent()
            }
            window.rememberViewport(298, 19)
            window.pin(setOf(1))
            val before = window.state.value.items
            val requests = source.requests.size
            source.insert(150, (10001..10010).toList())
            window.refresh()
            runCurrent()
            assertTrue(window.state.value.error is AppError.Conflict)
            assertEquals(before, window.state.value.items)
            assertFalse(window.state.value.loading)
            assertEquals(12, source.requests.size - requests)
            window.dispose()
        }

    @Test fun `ten thousand cards traverse forward backward and forward within three hundred retained summaries`() =
        runTest {
            val source = Source(10000)
            val window = open(source)
            forwardToEnd(window)
            assertEquals(
                10000,
                window.state.value.items
                    .last()
                    .id,
            )
            while (window.state.value.items
                    .first()
                    .id > 1
            ) {
                window.rememberViewport(
                    window.state.value.items
                        .first()
                        .id + 25,
                    7,
                )
                window.previous()
                runCurrent()
                assertTrue(window.state.value.items.size <= 300)
                assertNull(window.state.value.error)
            }
            assertFalse(window.state.value.hasEarlier)
            forwardToEnd(window)
            assertEquals(
                10000,
                window.state.value.items
                    .last()
                    .id,
            )
            assertTrue(source.requests.any { it.beforeTaskId != null })
            assertTrue(source.requests.any { it.anchorTaskId != null })
            assertTrue(source.requests.all { it.cursor == null || it.cursor in source.issued })
            window.dispose()
        }

    @Test fun `prepend preserves actual visible identity and displacement without fabricated row zero`() =
        runTest {
            val window = open(Source(1000))
            forwardToEnd(window)
            val first =
                window.state.value.items
                    .first()
                    .id
            window.rememberViewport(first + 25, 19)
            window.previous()
            runCurrent()
            assertEquals(BoardTaskViewport(first + 25, 19), window.state.value.restore)
            assertEquals(
                first - 50,
                window.state.value.items
                    .first()
                    .id,
            )
            val restore = window.state.value.restore
            window.rememberViewport(-1, 0)
            assertEquals(restore, window.state.value.restore)
            window.dispose()
        }

    @Test fun `pinned distant editor refuses eviction and retains current window`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            while (window.state.value.items.size < 300) {
                window.more()
                runCurrent()
            }
            window.pin(setOf(1))
            window.rememberViewport(290, 0)
            val rows = window.state.value.items
            window.more()
            runCurrent()
            assertEquals(rows, window.state.value.items)
            assertFalse(window.state.value.loading)
            window.pin(emptySet())
            window.more()
            runCurrent()
            assertEquals(
                350,
                window.state.value.items
                    .last()
                    .id,
            )
            assertEquals(300, window.state.value.items.size)
            window.dispose()
        }

    @Test fun `single active read keeps cards visible and rate limit stops requests until deadline`() =
        runTest {
            val source = Source(1000)
            var now = 10L
            val window = open(source) { now }
            val rows = window.state.value.items
            source.failure = AppError.RateLimited(500)
            window.more()
            window.more()
            runCurrent()
            assertEquals(rows, window.state.value.items)
            val requests = source.requests.size
            repeat(10) {
                window.more()
                window.refresh()
                window.previous()
            }
            runCurrent()
            assertEquals(requests, source.requests.size)
            source.failure = null
            now = 510
            window.more()
            runCurrent()
            assertEquals(100, window.state.value.items.size)
            assertNull(window.state.value.error)
            window.dispose()
        }

    @Test fun `explicit retry rearms the same forward edge exactly once after recovery`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            val boundary = BoardTaskWindowBoundary()
            val viewport = BoardTaskViewport(43, 0, 50)
            assertEquals(BoardTaskWindowBoundary.Direction.NEXT, boundary.claim(window.state.value, viewport, 50))
            source.failure = AppError.Network("Offline")
            window.more()
            runCurrent()
            val failed = window.state.value
            assertTrue(failed.error is AppError.Network)
            repeat(10) { assertNull(boundary.claim(failed, viewport, 50)) }

            window.refresh()
            runCurrent()
            val recovered = window.state.value
            assertEquals(failed.items, recovered.items)
            assertEquals(failed.collectionVersion, recovered.collectionVersion)
            assertNull(recovered.error)
            assertEquals(BoardTaskWindowBoundary.Direction.NEXT, boundary.claim(recovered, viewport, 50))
            repeat(10) { assertNull(boundary.claim(recovered, viewport, 50)) }
            window.more()
            runCurrent()
            assertEquals(
                100,
                window.state.value.items
                    .last()
                    .id,
            )
            window.dispose()
        }

    @Test fun `failed explicit retry and cooldown cannot create automatic continuation loops`() =
        runTest {
            val source = Source(1000)
            var now = 10L
            val window = open(source) { now }
            val boundary = BoardTaskWindowBoundary()
            val viewport = BoardTaskViewport(43, 0, 50)
            assertEquals(BoardTaskWindowBoundary.Direction.NEXT, boundary.claim(window.state.value, viewport, 50))
            source.failure = AppError.Network("Offline")
            window.more()
            runCurrent()
            source.failure = AppError.RateLimited(500)
            window.refresh()
            runCurrent()
            val failed = window.state.value
            val requests = source.requests.size
            repeat(10) {
                assertNull(boundary.claim(window.state.value, viewport, 50))
                window.refresh()
            }
            runCurrent()
            assertEquals(requests, source.requests.size)
            assertEquals(failed.interactionVersion, window.state.value.interactionVersion)
            now = 510
            window.refresh()
            runCurrent()
            assertEquals(BoardTaskWindowBoundary.Direction.NEXT, boundary.claim(window.state.value, viewport, 50))
            repeat(10) { assertNull(boundary.claim(window.state.value, viewport, 50)) }
            window.dispose()
        }

    @Test fun `changed revision rehydrates only owned retained prefix and keeps viewport`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            repeat(5) {
                window.more()
                runCurrent()
            }
            window.rememberViewport(200, 13)
            source.revision = "v2"
            source.failure = AppError.Conflict("changed", "paging_collection_changed")
            window.more()
            runCurrent()
            assertEquals(300, window.state.value.items.size)
            assertEquals("v2", window.state.value.collectionVersion)
            assertEquals(BoardTaskViewport(200, 13), window.state.value.restore)
            assertEquals(
                1,
                window.state.value.items
                    .first()
                    .id,
            )
            assertNull(window.state.value.error)
            assertTrue(source.requests.takeLast(6).all { it.anchorTaskId == null })
            window.dispose()
        }

    @Test fun `expired continuation cursor rehydrates the retained window once and preserves viewport`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            repeat(5) {
                window.more()
                runCurrent()
            }
            window.rememberViewport(200, 13)
            val original = window.state.value.items
            val previousReads = source.requests.size
            source.failure = AppError.Validation("Expired", code = "paging_cursor_invalid")

            window.more()
            runCurrent()

            val reads = source.requests.drop(previousReads)
            assertEquals(7, reads.size)
            assertTrue(reads.first().cursor != null)
            assertNull(reads[1].cursor)
            assertTrue(reads.drop(1).all { it.anchorTaskId == null })
            assertEquals(original, window.state.value.items)
            assertEquals(BoardTaskViewport(200, 13), window.state.value.restore)
            assertNull(window.state.value.error)
            window.more()
            runCurrent()
            assertEquals(
                350,
                window.state.value.items
                    .last()
                    .id,
            )
            window.dispose()
        }

    @Test fun `successful expired cursor recovery rearms the consumed visible edge exactly once`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            val boundary = BoardTaskWindowBoundary()
            val viewport = BoardTaskViewport(43, 0, 50)
            val original = window.state.value
            assertEquals(BoardTaskWindowBoundary.Direction.NEXT, boundary.claim(original, viewport, 50))
            source.failure = AppError.Validation("Expired", code = "paging_cursor_invalid")

            window.more()
            runCurrent()

            val recovered = window.state.value
            assertEquals(original.items, recovered.items)
            assertEquals(original.collectionVersion, recovered.collectionVersion)
            assertNull(recovered.error)
            assertEquals(BoardTaskWindowBoundary.Direction.NEXT, boundary.claim(recovered, viewport, 50))
            assertEquals(original.interactionVersion + 1, recovered.interactionVersion)
            repeat(10) { assertNull(boundary.claim(recovered, viewport, 50)) }
            window.more()
            runCurrent()
            assertEquals(100, window.state.value.items.size)
            window.dispose()
        }

    @Test fun `invalid cursor on initial read does not trigger recovery`() =
        runTest {
            val source = Source(1000)
            val error = AppError.Validation("Invalid", code = "paging_cursor_invalid")
            source.failure = error
            val window = BoardTaskWindowController(source, backgroundScope)

            window.open(owner, 1, query)
            runCurrent()

            assertEquals(1, source.requests.size)
            assertNull(source.requests.single().cursor)
            assertEquals(error, window.state.value.error)
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            window.dispose()
        }

    @Test fun `unknown validation on continuation remains an ordinary error`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            val original = window.state.value.items
            val error = AppError.Validation("Invalid", code = "other_validation")
            source.failure = error
            val previousReads = source.requests.size

            window.more()
            runCurrent()

            assertEquals(1, source.requests.size - previousReads)
            assertTrue(source.requests.last().cursor != null)
            assertEquals(error, window.state.value.error)
            assertEquals(original, window.state.value.items)
            window.dispose()
        }

    @Test fun `invalid cursor on cursor free anchor read does not trigger recovery`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            window.applyMove(window.state.value)
            val error = AppError.Validation("Invalid", code = "paging_cursor_invalid")
            source.failure = error
            val previousReads = source.requests.size

            window.more()
            runCurrent()

            assertEquals(1, source.requests.size - previousReads)
            assertNull(source.requests.last().cursor)
            assertEquals(50, source.requests.last().anchorTaskId)
            assertEquals(error, window.state.value.error)
            window.dispose()
        }

    @Test fun `invalid cursor during anchored recovery fails without recursive retry`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            val original = window.state.value.items
            val error = AppError.Validation("Invalid", code = "paging_cursor_invalid")
            source.failures.addAll(listOf(error, error))
            val previousReads = source.requests.size

            window.more()
            runCurrent()

            val reads = source.requests.drop(previousReads)
            assertEquals(2, reads.size)
            assertTrue(reads.first().cursor != null)
            assertNull(reads.last().cursor)
            assertEquals(error, window.state.value.error)
            assertEquals(original, window.state.value.items)
            assertFalse(window.state.value.loading)
            val boundary = BoardTaskWindowBoundary()
            val viewport = BoardTaskViewport(43, 0, 50)
            repeat(10) { assertNull(boundary.claim(window.state.value, viewport, 50)) }
            runCurrent()
            assertEquals(2, source.requests.size - previousReads)
            window.dispose()
        }

    @Test fun `late response after query replacement cannot publish old rows`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            val held = CompletableDeferred<Unit>()
            source.hold = held
            window.more()
            runCurrent()
            source.hold = null
            window.open(owner, 1, query.copy(query = "replacement"))
            runCurrent()
            val replacement = window.state.value
            held.complete(Unit)
            runCurrent()
            assertEquals(replacement, window.state.value)
            window.dispose()
        }

    @Test fun `short recovery pages cannot cause unbounded reads or publish a partial prefix`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            repeat(5) {
                window.more()
                runCurrent()
            }
            window.rememberViewport(200, 13)
            val original = window.state.value.items
            val previousReads = source.requests.size
            source.revision = "v2"
            source.pageSize = 1
            window.refresh()
            runCurrent()
            assertEquals(6, source.requests.size - previousReads)
            assertEquals(original, window.state.value.items)
            assertEquals("v1", window.state.value.collectionVersion)
            assertTrue(window.state.value.error is AppError.Conflict)
            assertFalse(window.state.value.loading)
            window.dispose()
        }

    @Test fun `page completion uses latest real viewport instead of the read start position`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            repeat(5) {
                window.more()
                runCurrent()
            }
            window.rememberViewport(280, 3)
            val held = CompletableDeferred<Unit>()
            source.hold = held
            window.more()
            runCurrent()
            window.rememberViewport(230, 21)
            held.complete(Unit)
            runCurrent()
            assertEquals(BoardTaskViewport(230, 21), window.state.value.restore)
            assertTrue(
                window.state.value.items
                    .any { it.id == 230 },
            )
            assertEquals(300, window.state.value.items.size)
            window.dispose()
        }

    @Test fun `owner replacement clears cards and fences an uncancelable late response`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            val held = CompletableDeferred<Unit>()
            source.hold = held
            window.more()
            runCurrent()
            source.collectionOwner.value = owner.copy(accountId = 8)
            runCurrent()
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            held.complete(Unit)
            runCurrent()
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            window.dispose()
        }

    @Test fun `terminal authorization failure clears content instead of retaining protected summaries`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            source.failure = AppError.Access("Access changed")
            window.more()
            runCurrent()
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            assertTrue(window.state.value.error is AppError.Access)
            assertFalse(window.state.value.hasMore)
            window.dispose()
        }

    @Test fun `explicit billing feature denial cannot expose previously loaded protected summaries`() =
        runTest {
            val source = Source(1000)
            val window = open(source)
            source.failure = AppError.FeatureDenied("Access changed", feature = "kanban")
            window.more()
            runCurrent()
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            assertTrue(window.state.value.error is AppError.FeatureDenied)
            assertFalse(window.state.value.loading)
            assertFalse(window.state.value.hasMore)
            window.dispose()
        }

    private fun TestScope.open(
        source: Source,
        clock: () -> Long = { 0 },
    ): BoardTaskWindowController {
        val window = BoardTaskWindowController(source, backgroundScope, clock)
        window.open(owner, 1, query)
        runCurrent()
        assertEquals(50, window.state.value.items.size)
        return window
    }

    private fun TestScope.forwardToEnd(window: BoardTaskWindowController) {
        var reads = 0
        while (window.state.value.hasMore) {
            val items = window.state.value.items
            window.rememberViewport(items[(items.size - 25).coerceAtLeast(0)].id, 6)
            window.more()
            runCurrent()
            assertTrue(window.state.value.items.size <= 300)
            assertNull(window.state.value.error)
            assertTrue(++reads < 300)
        }
    }

    private inner class Source(
        count: Int,
    ) : BoardTaskPageRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(owner)
        private var rows = (1..count).map(::summary)
        val requests = mutableListOf<BoardTaskPageQuery>()
        val issued = mutableMapOf<String, Int>()
        var revision = "v1"
        var pageSize = 50
        var failure: AppError? = null
        val failures = ArrayDeque<AppError>()
        var hold: CompletableDeferred<Unit>? = null

        fun prepend(ids: List<Int>) {
            insert(0, ids)
        }

        fun insert(
            index: Int,
            ids: List<Int>,
        ) {
            rows = rows.take(index) + ids.map(::summary) + rows.drop(index)
            revision = "v2"
        }

        override suspend fun page(
            workspaceId: Int,
            query: BoardTaskPageQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<BoardTaskSummaryPage> {
            assertEquals(1, workspaceId)
            assertEquals(owner, expectedOwner)
            requests.add(query)
            val captured = hold
            if (captured != null) withContext(NonCancellable) { captured.await() }
            if (failures.isNotEmpty()) return Outcome.Failure(failures.removeFirst())
            failure?.let {
                failure = null
                return Outcome.Failure(it)
            }
            return Outcome.Success(response(query))
        }

        private fun response(query: BoardTaskPageQuery): BoardTaskSummaryPage {
            val before = query.beforeTaskId?.let { boundary -> rows.indexOfFirst { it.id == boundary } }
            val start = startIndex(query, before)
            val items = if (before != null) rows.subList(start, before) else rows.drop(start).take(pageSize)
            val nextIndex = if (before != null) start else start + items.size
            val more = if (before != null) start > 0 else nextIndex < rows.size
            val next = if (more) "issued-${issued.size + 1}".also { issued[it] = nextIndex } else null
            return BoardTaskSummaryPage(
                CollectionPage(items, next, revision, rows.size),
                query.anchorTaskId != null || before != null,
            )
        }

        private fun startIndex(
            query: BoardTaskPageQuery,
            before: Int?,
        ): Int =
            query.cursor?.let { requireNotNull(issued[it]) }
                ?: before?.let { (it - 50).coerceAtLeast(0) }
                ?: query.anchorTaskId?.let { id -> rows.indexOfFirst { it.id == id } }
                ?: 0
    }

    private fun summary(id: Int) =
        BoardTaskSummary(
            id,
            2,
            "Task $id",
            "preview",
            "Open",
            id.toLong(),
            "None",
            "",
            false,
            false,
            null,
            null,
            null,
            null,
            0,
            0,
            0,
            "None",
            emptyList(),
        )
}
