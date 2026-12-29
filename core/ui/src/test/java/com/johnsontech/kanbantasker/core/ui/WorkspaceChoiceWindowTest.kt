package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WorkspaceChoiceWindowTest {
    @Test fun `all off-page workspaces remain reachable in both directions with at most 300 resident rows`() =
        runTest {
            val server = Server()
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            val forward =
                paging.state.value.items
                    .mapTo(mutableSetOf(), Workspace::id)
            repeat(100) {
                val state = paging.state.value
                if (state.hasMore) {
                    paging.observe(viewport(state, state.items.last().id))
                    paging.actions().loadMore()
                    runCurrent()
                    assertTrue(paging.state.value.items.size <= 300)
                    assertEquals(2503, paging.state.value.totalCount)
                    forward.addAll(
                        paging.state.value.items
                            .map(Workspace::id),
                    )
                }
            }
            assertFalse(paging.state.value.hasMore)
            assertEquals(server.rows.map(Workspace::id).toSet(), forward)
            assertTrue(server.calls.any { it.anchor != null && it.cursor == null })
            val reverse =
                paging.state.value.items
                    .mapTo(mutableSetOf(), Workspace::id)
            repeat(100) {
                val state = paging.state.value
                if (state.hasEarlier) {
                    paging.observe(viewport(state, state.items.first().id))
                    paging.actions().loadEarlier()
                    runCurrent()
                    assertTrue(paging.state.value.items.size <= 300)
                    assertEquals(2503, paging.state.value.totalCount)
                    reverse.addAll(
                        paging.state.value.items
                            .map(Workspace::id),
                    )
                }
            }
            assertFalse(paging.state.value.hasEarlier)
            assertEquals(server.rows.map(Workspace::id).toSet(), reverse)
            assertEquals(
                server.rows.first().id,
                paging.state.value.items
                    .first()
                    .id,
            )
            assertTrue(server.calls.filter { it.before != null }.all { it.cursor == null && it.anchor == null })
        }

    @Test fun `anchored refresh verifies its earlier side and preserves the latest identity and pixels`() =
        runTest {
            val server = Server()
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            val first = paging.state.value
            val visible = first.items[20].id
            paging.observe(viewport(first, visible, 13))
            paging.retry()
            runCurrent()
            assertEquals(listOf(null, visible), server.calls.filter { it.before == null }.map { it.anchor })
            assertEquals(visible, server.calls.last().before)
            assertEquals(
                visible,
                paging.state.value.viewport
                    ?.workspaceId,
            )
            assertEquals(
                13,
                paging.state.value.viewport
                    ?.scrollOffset,
            )
            assertTrue(paging.state.value.hasEarlier)
            assertEquals(2503, paging.state.value.totalCount)
        }

    @Test fun `collection-change recovery is bounded and never replays an old cursor`() =
        runTest {
            val server = Server()
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            paging.observe(viewport(paging.state.value, server.rows.first().id))
            val oldCursor = paging.state.value.nextCursor
            server.version = "v2"
            paging.loadMore()
            runCurrent()
            assertEquals("v2", paging.state.value.collectionVersion)
            assertEquals(4, server.calls.size)
            assertEquals(1, server.calls.count { it.cursor == oldCursor })
            server.intercept = { Outcome.Failure(AppError.Conflict("Changed", code = "paging_collection_changed")) }
            paging.loadMore()
            runCurrent()
            assertEquals(5, server.calls.size)
            assertTrue(paging.state.value.refreshRequired)
            assertNull(paging.state.value.totalCount)
            assertNull(paging.state.value.collectionVersion)
            paging.loadMore()
            runCurrent()
            assertEquals(5, server.calls.size)
        }

    @Test fun `a same-account replacement session rejects an uncancellable old result`() =
        runTest {
            val server = Server()
            val pending = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            server.intercept = { request ->
                if (request.owner?.sessionGeneration == 1L) withContext(NonCancellable) { pending.await() } else null
            }
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            server.collectionOwner.value = CollectionOwner("test", 1, 2, 1)
            runCurrent()
            val published = paging.state.value.items
            pending.complete(page(listOf(Workspace(999999, "Old result")), 1))
            runCurrent()
            assertEquals(published, paging.state.value.items)
            assertFalse(
                paging.state.value.items
                    .any { it.id == 999999 },
            )
            assertEquals(2503, paging.state.value.totalCount)
        }

    @Test fun `partial empty results never become authoritative empty choices`() =
        runTest {
            val server = Server()
            server.intercept = { page(emptyList(), 5) }
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            assertTrue(paging.state.value.error is AppError.Conflict)
            assertNull(paging.state.value.totalCount)
            server.intercept = { page(emptyList(), 0) }
            paging.startOfList()
            runCurrent()
            assertNull(paging.state.value.error)
            assertEquals(0, paging.state.value.totalCount)
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
        }

    @Test fun `repeated cursor and mismatched backward revision withdraw paging authority`() =
        runTest {
            val server = Server()
            server.intercept = { page(listOf(Workspace(if (it.cursor == null) 1 else 2, "Row")), 100, cursor = "loop") }
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            paging.loadMore()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            assertNull(paging.state.value.nextCursor)
            assertNull(paging.state.value.totalCount)
            server.intercept = { null }
            paging.startOfList()
            runCurrent()
            repeat(7) {
                paging.observe(
                    viewport(
                        paging.state.value,
                        paging.state.value.items
                            .last()
                            .id,
                    ),
                )
                paging.loadMore()
                runCurrent()
            }
            val first =
                paging.state.value.items
                    .first()
                    .id
            paging.observe(viewport(paging.state.value, first))
            server.intercept = { if (it.before != null) page(server.rows.take(50), 2503, version = "other", anchored = true) else null }
            paging.loadEarlier()
            runCurrent()
            assertEquals(
                first,
                paging.state.value.items
                    .first()
                    .id,
            )
            assertTrue(paging.state.value.refreshRequired)
            assertNull(paging.state.value.collectionVersion)
            assertNull(paging.state.value.totalCount)
        }

    @Test fun `restoration refuses active gestures and changed identity pixels owner or publication`() {
        val restore = WorkspaceChoiceViewport(190, 7, 4, 9)
        val state =
            WorkspaceChoiceState(
                items = (1..300).map { Workspace(it, "Row") },
                readerGeneration = 4,
                publication = 9,
                viewport = restore,
            )
        assertEquals(189, workspaceChoiceRestoreAdmission(state, restore.copy(publication = 8), restore, false))
        assertNull(workspaceChoiceRestoreAdmission(state, restore, restore, true))
        assertNull(workspaceChoiceRestoreAdmission(state, restore, restore.copy(workspaceId = 240), false))
        assertNull(workspaceChoiceRestoreAdmission(state, restore.copy(scrollOffset = 13), restore, false))
        assertNull(workspaceChoiceRestoreAdmission(state, restore, restore.copy(readerGeneration = 3), false))
        assertNull(workspaceChoiceRestoreAdmission(state.copy(publication = 10), restore, restore, false))
    }

    @Test fun `eviction never replaces a newer viewport and rejects stale observer callbacks`() =
        runTest {
            val server = Server()
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            val old = viewport(paging.state.value, server.rows.first().id, 13)
            repeat(6) {
                paging.observe(
                    viewport(
                        paging.state.value,
                        paging.state.value.items
                            .last()
                            .id,
                        7,
                    ),
                )
                paging.loadMore()
                runCurrent()
            }
            val current = paging.state.value.viewport
            paging.actions().observe(old)
            assertEquals(current, paging.state.value.viewport)
            assertFalse(
                paging.state.value.items
                    .any { it.id == server.rows.first().id },
            )
        }

    @Test fun `known stale cursor withdraws authority while its replacement read is still pending`() =
        runTest {
            val server = Server()
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            val pending = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            server.intercept = { request ->
                if (request.cursor !=
                    null
                ) {
                    Outcome.Failure(AppError.Conflict("Changed", code = "paging_collection_changed"))
                } else {
                    pending.await()
                }
            }
            paging.loadMore()
            runCurrent()
            assertTrue(paging.state.value.loading)
            assertNull(paging.state.value.totalCount)
            assertNull(paging.state.value.collectionVersion)
            assertFalse(paging.state.value.hasMore)
            pending.complete(page(server.rows.take(50), 2503, "new"))
            runCurrent()
            assertEquals(2503, paging.state.value.totalCount)
        }

    @Test fun `partial terminal first page and discarded anchor cannot hide off-page workspaces`() =
        runTest {
            val server = Server()
            server.intercept = { page(listOf(server.rows.first()), 2503) }
            val paging = WorkspaceChoicePaging(server, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            assertNull(paging.state.value.totalCount)
            server.intercept = { null }
            paging.startOfList()
            runCurrent()
            paging.observe(viewport(paging.state.value, server.rows[20].id))
            server.intercept = { page(server.rows.take(50), 2503, "new", anchored = true) }
            paging.refresh()
            runCurrent()
            assertTrue(paging.state.value.refreshRequired)
            assertNull(paging.state.value.collectionVersion)
        }

    private data class Read(
        val query: String,
        val cursor: String?,
        val anchor: Int?,
        val before: Int?,
        val owner: CollectionOwner?,
    )

    private class Server : WorkspaceCatalogRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
        val rows = (1..2503).map { Workspace(it * 7 + 3, "Workspace $it") }
        val calls = mutableListOf<Read>()
        var version = "v1"
        var intercept: suspend (Read) -> Outcome<WorkspaceCatalogPage>? = { null }
        private var sequence = 0
        private val cursors = mutableMapOf<String, Pair<Int, String>>()

        override suspend fun metadata(
            workspaceId: Int,
            expectedOwner: CollectionOwner?,
        ) = rows.firstOrNull { it.id == workspaceId }?.let { Outcome.Success(it) }
            ?: Outcome.Failure(AppError.NotFound("Unavailable"))

        override suspend fun page(
            query: WorkspaceCatalogQuery,
            expectedOwner: CollectionOwner?,
        ): Outcome<WorkspaceCatalogPage> {
            val request = Read(query.query, query.cursor, query.anchorWorkspaceId, query.beforeWorkspaceId, expectedOwner)
            calls += request
            intercept(request)?.let { return it }
            if (expectedOwner != collectionOwner.value) return Outcome.Failure(AppError.Authentication("Changed owner"))
            val token = query.cursor?.let { cursors.getValue(it) }
            if (token != null &&
                token.second != version
            ) {
                return Outcome.Failure(AppError.Conflict("Changed", code = "paging_collection_changed"))
            }
            val range = range(request, token?.first ?: 0)
            val next = nextCursor(range, query.beforeWorkspaceId != null)
            return page(
                rows.subList(range.first, range.second),
                rows.size,
                next,
                version,
                query.anchorWorkspaceId != null || query.beforeWorkspaceId != null,
            )
        }

        private fun range(
            request: Read,
            cursorPosition: Int,
        ): Pair<Int, Int> {
            val before = request.before?.let { id -> rows.indexOfFirst { it.id == id } }
            if (before != null) return (before - 50).coerceAtLeast(0) to before
            val start = request.anchor?.let { id -> rows.indexOfFirst { it.id == id } } ?: cursorPosition
            return start to (start + 50).coerceAtMost(rows.size)
        }

        private fun nextCursor(
            range: Pair<Int, Int>,
            backwards: Boolean,
        ): String? {
            val position = if (backwards) range.first.takeIf { it > 0 } else range.second.takeIf { it < rows.size }
            if (position == null) return null
            val token = "opaque-${++sequence}"
            cursors[token] = position to version
            return token
        }
    }

    private companion object {
        fun viewport(
            state: WorkspaceChoiceState,
            id: Int,
            offset: Int = 7,
        ) = WorkspaceChoiceViewport(id, offset, state.readerGeneration, state.publication)

        fun page(
            rows: List<Workspace>,
            total: Int,
            cursor: String? = null,
            version: String = "v1",
            anchored: Boolean = false,
        ): Outcome<WorkspaceCatalogPage> =
            Outcome.Success(WorkspaceCatalogPage(CollectionPage(rows, cursor, version, total), total, 0, anchored))
    }
}
