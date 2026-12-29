package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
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
class BoardChoiceWindowTest {
    @Test fun `1000 real board IDs roundtrip in 300 rows with exact pixel and whole counts`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repeat(30) {
                observeEdge(paging, false)
                paging.loadMore()
                runCurrent()
                assertWindow(paging)
            }
            assertEquals(
                1000,
                paging.state.value.items
                    .last()
                    .id,
            )
            assertFalse(paging.state.value.hasMore)
            assertTrue(paging.state.value.hasEarlier)
            repeat(25) {
                observeEdge(paging, true)
                paging.loadEarlier()
                runCurrent()
                assertWindow(paging)
            }
            assertEquals(
                1,
                paging.state.value.items
                    .first()
                    .id,
            )
            assertFalse(paging.state.value.hasEarlier)
            assertTrue(repository.requests.any { it.before != null })
            assertTrue(repository.requests.any { it.anchor != null })
            assertTrue(repository.requests.size < 60)
        }

    @Test fun `held forward read protects newer upward pixel without warning and later edge still progresses`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repeat(5) {
                paging.loadMore()
                runCurrent()
            }
            val held = CompletableDeferred<Unit>()
            repository.gate = held
            observeEdge(paging, false)
            paging.loadMore()
            runCurrent()
            val state = paging.state.value
            paging.observe(BoardChoiceViewport(1, 27, state.readerGeneration, state.publication))
            try {
                held.complete(Unit)
                runCurrent()
                assertEquals(
                    (1..300).toList(),
                    paging.state.value.items
                        .map { it.id },
                )
                assertEquals(
                    27,
                    paging.state.value.viewport
                        ?.offset,
                )
                assertNull(paging.state.value.error)
                assertFalse(paging.state.value.refreshRequired)
                assertEquals(1000, paging.state.value.totalCount)
                assertEquals("v1", paging.state.value.collectionVersion)
                repository.gate = null
                observeEdge(paging, false)
                paging.loadMore()
                runCurrent()
                assertEquals(
                    349,
                    paging.state.value.items
                        .last()
                        .id,
                )
                assertWindow(paging)
            } finally {
                held.complete(Unit)
                runCurrent()
            }
        }

    @Test fun `refresh uses an exact earlier proof rather than guessing from IDs and preserves transient rows`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            val original = paging.state.value
            paging.observe(BoardChoiceViewport(40, 19, original.readerGeneration, original.publication))
            paging.retry()
            runCurrent()
            assertEquals(
                40,
                paging.state.value.items
                    .first()
                    .id,
            )
            assertTrue(paging.state.value.hasEarlier)
            assertEquals(listOf(40, 40), repository.requests.takeLast(2).map { it.anchor ?: it.before })
            assertWindow(paging, expectedOffset = 19)
            val healthy = paging.state.value
            repository.failure = AppError.Network("Unavailable")
            paging.retry()
            runCurrent()
            assertEquals(healthy.items, paging.state.value.items)
            assertEquals(healthy.totalCount, paging.state.value.totalCount)
            assertEquals(healthy.collectionVersion, paging.state.value.collectionVersion)
            assertEquals(healthy.viewport, paging.state.value.viewport)
        }

    @Test fun `held old query or owner read cannot publish into the replacement scope`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            val held = CompletableDeferred<Unit>()
            repository.gate = held
            paging.loadMore()
            runCurrent()
            repository.gate = null
            paging.search("new raw query")
            runCurrent()
            val replacement = paging.state.value
            try {
                held.complete(Unit)
                runCurrent()
                assertEquals(replacement, paging.state.value)
                repository.collectionOwner.value = CollectionOwner("test", 2, 2, 2)
                runCurrent()
                assertNull(paging.state.value.workspaceId)
                assertTrue(
                    paging.state.value.items
                        .isEmpty(),
                )
            } finally {
                held.complete(Unit)
                runCurrent()
            }
        }

    @Test fun `retired rendered bookmark and selection cannot target a newer window`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            val old = paging.state.value
            paging.search("different")
            runCurrent()
            paging.observe(BoardChoiceViewport(1, 99, old.readerGeneration, old.publication))
            assertNull(paging.state.value.viewport)
            assertTrue(paging.detail(1, old.readerGeneration, old.publication) is Outcome.Failure)
            assertEquals(0, repository.metadataReads)
        }

    @Test fun `nonadvancing inclusive page is rejected but exact EOF is accepted without false count`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repeat(5) {
                paging.loadMore()
                runCurrent()
            }
            repository.anchorOnly = true
            paging.loadMore()
            runCurrent()
            assertTrue(paging.state.value.error is AppError.Validation)
            assertEquals(300, paging.state.value.items.size)
            assertEquals(1000, paging.state.value.totalCount)
            repository.anchorOnly = false
            paging.retry()
            runCurrent()
            repeat(30) {
                observeEdge(paging, false)
                paging.loadMore()
                runCurrent()
            }
            assertNull(paging.state.value.error)
            assertEquals(
                1000,
                paging.state.value.items
                    .last()
                    .id,
            )
            assertFalse(paging.state.value.hasMore)
        }

    private fun observeEdge(
        paging: BoardChoicePaging,
        earlier: Boolean,
    ) {
        val state = paging.state.value
        val row = if (earlier) state.items.take(10).last() else state.items.takeLast(10).first()
        paging.observe(BoardChoiceViewport(row.id, 13, state.readerGeneration, state.publication))
    }

    @Test fun `known stale held refresh withdraws old metadata and retargets latest visible ID once`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repeat(5) {
                paging.loadMore()
                runCurrent()
            }
            observeEdge(paging, false)
            val held = CompletableDeferred<Unit>()
            repository.gate = held
            repository.version = "v2"
            repository.failureOnce = AppError.Conflict("Changed", "paging_collection_changed")
            paging.loadMore()
            runCurrent()
            assertNull(paging.state.value.collectionVersion)
            assertNull(paging.state.value.totalCount)
            assertFalse(paging.state.value.hasMore)
            val current = paging.state.value
            paging.observe(BoardChoiceViewport(1, 27, current.readerGeneration, current.publication))
            try {
                held.complete(Unit)
                runCurrent()
                assertEquals(
                    1,
                    paging.state.value.items
                        .first()
                        .id,
                )
                assertEquals(
                    27,
                    paging.state.value.viewport
                        ?.offset,
                )
                assertEquals("v2", paging.state.value.collectionVersion)
                assertEquals(1000, paging.state.value.totalCount)
                assertNull(paging.state.value.error)
                assertFalse(paging.state.value.refreshRequired)
                assertEquals(listOf(300, 291, 1), repository.requests.filter { it.anchor != null }.map { it.anchor })
            } finally {
                held.complete(Unit)
                runCurrent()
            }
        }

    private fun assertWindow(
        paging: BoardChoicePaging,
        expectedOffset: Int = 13,
    ) {
        val state = paging.state.value
        assertTrue(state.items.size <= 300)
        assertEquals(
            state.items.size,
            state.items
                .map { it.id }
                .distinct()
                .size,
        )
        assertEquals(1000, state.totalCount)
        assertEquals("v1", state.collectionVersion)
        assertEquals(1000, state.activeCount)
        assertNull(state.error)
        state.viewport?.let { viewport ->
            assertEquals(expectedOffset, viewport.offset)
            assertEquals(
                state.items.indexOfFirst { it.id == viewport.id } + if (state.hasEarlier) 1 else 0,
                boardChoiceRestoreIndex(state, viewport),
            )
        }
    }

    @Test fun `gesture admission reopens vetoed edge and publication never rewinds newer input`() {
        val admission = BoardChoiceScrollAdmission()
        val sameEdge = "6:later:1:300"
        admission.observe(sameEdge)
        assertTrue(admission.admit(sameEdge))
        assertFalse(admission.admit(sameEdge))
        admission.observe(null)
        admission.observe(sameEdge)
        assertTrue(admission.admit(sameEdge))
        val bookmark = BoardChoiceViewport(123, 17, 4, 9)
        val state =
            BoardChoiceState(
                workspaceId = 7,
                items = (100..149).map { BoardCatalogItem(it, 7, "Board $it", "") },
                readerGeneration = 4,
                publication = 9,
                hasEarlier = true,
                viewport = bookmark,
            )
        val beforePublication = bookmark.copy(publication = 8)
        assertNull(boardChoiceRestoreAdmission(state, beforePublication, bookmark, scrolling = true))
        assertEquals(24, boardChoiceRestoreAdmission(state, beforePublication, bookmark, scrolling = false))
        assertEquals(17, state.viewport?.offset)
        assertNull(boardChoiceRestoreAdmission(state, beforePublication, bookmark.copy(offset = 18), scrolling = false))
        assertNull(boardChoiceRestoreAdmission(state, beforePublication, bookmark.copy(id = 124), scrolling = false))
        assertNull(boardChoiceRestoreAdmission(state, bookmark.copy(readerGeneration = 5), bookmark, scrolling = false))
        assertNull(boardChoiceRestoreAdmission(state.copy(readerGeneration = 5), bookmark, bookmark, scrolling = false))
        assertNull(boardChoiceRestoreAdmission(state, beforePublication, visible = null, scrolling = false))
        val trimmed = state.copy(items = (110..159).map { BoardCatalogItem(it, 7, "Board $it", "") })
        assertEquals(14, boardChoiceRestoreAdmission(trimmed, beforePublication, bookmark, scrolling = false))
    }

    @Test fun `deleted offscreen boundary has one scope proof and reanchors latest real visible board`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repeat(5) {
                paging.loadMore()
                runCurrent()
            }
            observeEdge(paging, false)
            val before = repository.requests.size
            repository.missingAnchors = setOf(300)
            paging.loadMore()
            runCurrent()
            assertEquals(
                291,
                paging.state.value.items
                    .first()
                    .id,
            )
            assertEquals(
                13,
                paging.state.value.viewport
                    ?.offset,
            )
            assertNull(paging.state.value.error)
            assertEquals(4, repository.requests.size - before)
            assertEquals(1, repository.requests.drop(before).count { it.cursor == null && it.anchor == null && it.before == null })
        }

    @Test fun `missing visible boundary never becomes authorized empty and scope proof is finite`() =
        runTest {
            val repository = WindowRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repeat(5) {
                paging.loadMore()
                runCurrent()
            }
            observeEdge(paging, false)
            val retained = paging.state.value.items
            val before = repository.requests.size
            repository.missingAnchors = setOf(300, 291)
            paging.loadMore()
            runCurrent()
            assertEquals(retained, paging.state.value.items)
            assertNull(paging.state.value.collectionVersion)
            assertNull(paging.state.value.totalCount)
            assertTrue(paging.state.value.refreshRequired)
            assertEquals(3, repository.requests.size - before)
            assertEquals(1, repository.requests.drop(before).count { it.cursor == null && it.anchor == null && it.before == null })
        }

    @Test fun `scope denial retires missing boundary but transient proof retains protected rows without metadata`() =
        runTest {
            suspend fun assertProof(
                error: AppError,
                retained: Boolean,
            ) {
                val repository = WindowRepository()
                val paging = BoardChoicePaging(repository, backgroundScope)
                runCurrent()
                paging.open(7)
                runCurrent()
                repeat(5) {
                    paging.loadMore()
                    runCurrent()
                }
                observeEdge(paging, false)
                val before = repository.requests.size
                repository.missingAnchors = setOf(300)
                repository.scopeFailure = error
                paging.loadMore()
                runCurrent()
                assertEquals(
                    retained,
                    paging.state.value.items
                        .isNotEmpty(),
                )
                assertNull(paging.state.value.totalCount)
                assertNull(paging.state.value.collectionVersion)
                assertEquals(2, repository.requests.size - before)
            }
            assertProof(AppError.Access("Denied"), false)
            assertProof(AppError.Network("Unavailable"), true)
        }

    private data class Read(
        val cursor: String?,
        val anchor: Int?,
        val before: Int?,
    )

    private class WindowRepository : BoardCatalogRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
        val requests = mutableListOf<Read>()
        var gate: CompletableDeferred<Unit>? = null
        var failure: AppError? = null
        var failureOnce: AppError? = null
        var version = "v1"
        var missingAnchors: Set<Int> = emptySet()
        var scopeFailure: AppError? = null
        var anchorOnly = false
        var metadataReads = 0

        override suspend fun page(
            workspaceId: Int,
            query: String,
            cursor: String?,
            includeArchived: Boolean,
            anchorBoardId: Int?,
            expectedOwner: CollectionOwner?,
            beforeBoardId: Int?,
        ): Outcome<BoardCatalogPage> {
            assertEquals(collectionOwner.value, expectedOwner)
            assertFalse(includeArchived)
            requests += Read(cursor, anchorBoardId, beforeBoardId)
            val read = Read(cursor, anchorBoardId, beforeBoardId)
            initialFailure(read)?.let { return Outcome.Failure(it) }
            val captured = gate
            if (captured != null) withContext(NonCancellable) { captured.await() }
            failure?.let { return Outcome.Failure(it) }
            return createPage(workspaceId, read)
        }

        private fun initialFailure(read: Read): AppError? {
            val once = failureOnce
            failureOnce = null
            return when {
                once != null -> once
                read.anchor in missingAnchors || read.before in missingAnchors -> AppError.NotFound()
                read.anchor == null && read.before == null && read.cursor == null -> scopeFailure
                else -> null
            }
        }

        private fun firstId(read: Read) =
            when {
                read.before != null -> (read.before - 50).coerceAtLeast(1)
                read.anchor != null -> read.anchor
                read.cursor != null -> read.cursor.substringAfter(":").toInt()
                else -> 1
            }

        private fun createPage(
            workspaceId: Int,
            read: Read,
        ): Outcome<BoardCatalogPage> {
            val start = firstId(read)
            val end = if (read.before != null) read.before - 1 else (start + 49).coerceAtMost(1000)
            val ids = if (anchorOnly) listOf(requireNotNull(read.anchor)) else (start..end).toList()
            val next = if (read.before != null) "before:$start".takeIf { start > 1 } else "offset:${end + 1}".takeIf { end < 1000 }
            val rows = ids.map { BoardCatalogItem(it, workspaceId, "Board $it", "Preview") }
            return Outcome.Success(
                BoardCatalogPage(
                    CollectionPage(rows, next, version, 1000),
                    1000,
                    0,
                    read.anchor != null || read.before != null,
                ),
            )
        }

        override suspend fun metadata(
            workspaceId: Int,
            boardId: Int,
            expectedOwner: CollectionOwner?,
        ): Outcome<Board> {
            metadataReads++
            return Outcome.Success(Board(boardId, workspaceId, name = "Full selected scalar", notes = "Untruncated metadata"))
        }
    }
}
