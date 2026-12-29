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
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardChoicePagingTest {
    @Test fun `scroll continuation is single flight and failure pauses until explicit retry`() =
        runTest {
            val repository = Repository()
            val pending = CompletableDeferred<Outcome<BoardCatalogPage>>()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repository.read = { _, _, _ -> pending.await() }
            repeat(3) { paging.loadMore() }
            runCurrent()
            assertEquals(2, repository.reads.size)
            pending.complete(Outcome.Failure(AppError.Network("Offline")))
            runCurrent()
            repeat(3) { paging.loadMore() }
            runCurrent()
            assertEquals(2, repository.reads.size)
            assertEquals(
                listOf(1),
                paging.state.value.items
                    .map { it.id },
            )
            repository.read = { _, _, _ -> page(1) }
            paging.retry()
            runCurrent()
            assertEquals(3, repository.reads.size)
        }

    @Test fun `opening for previous session cannot discover boards as replacement session`() =
        runTest {
            val repository = Repository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            val original = requireNotNull(repository.collectionOwner.value)
            repository.collectionOwner.value = original.copy(sessionGeneration = original.sessionGeneration + 1)
            runCurrent()
            paging.open(7, original)
            runCurrent()
            assertTrue(paging.state.value.error is AppError.Authentication)
            assertTrue(repository.reads.isEmpty())
        }

    @Test fun `overlength search preserves full draft and never searches a truncated prefix`() =
        runTest {
            val repository = Repository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            val query = "x".repeat(501)
            paging.search(query)
            paging.retry()
            paging.loadMore()
            runCurrent()
            assertEquals(query, paging.state.value.query)
            assertTrue(paging.state.value.error is AppError.Validation)
            assertFalse(paging.state.value.loading)
            assertEquals(1, repository.reads.size)
            paging.search("corrected")
            runCurrent()
            assertEquals("corrected", repository.reads.last().second)
        }

    @Test fun `closed picker is idle and open loads one page with explicit continuation`() =
        runTest {
            val repository = Repository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            assertEquals(0, repository.reads.size)
            paging.open(7)
            runCurrent()
            assertEquals(200, paging.state.value.totalCount)
            assertEquals(listOf(null), repository.reads.map { it.third })
            paging.loadMore()
            runCurrent()
            assertEquals(
                listOf(1, 2),
                paging.state.value.items
                    .map { it.id },
            )
            assertFalse(paging.state.value.hasMore)
        }

    @Test fun `search is server-wide and resets the cursor`() =
        runTest {
            val repository = Repository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repository.read = { _, query, cursor ->
                assertEquals("outside", query)
                assertEquals(null, cursor)
                page(900, cursor = null)
            }
            paging.search("outside")
            runCurrent()
            assertEquals(
                listOf(900),
                paging.state.value.items
                    .map { it.id },
            )
        }

    @Test fun `owner replacement clears destination and rejects a delayed page`() =
        runTest {
            val repository = Repository()
            val pending = CompletableDeferred<Outcome<BoardCatalogPage>>()
            repository.read = { _, _, _ -> withContext(NonCancellable) { pending.await() } }
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repository.collectionOwner.value = CollectionOwner("test", 1, 2, 1)
            runCurrent()
            pending.complete(page(99))
            runCurrent()
            assertEquals(null, paging.state.value.workspaceId)
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
        }

    @Test fun `new workspace rejects delayed metadata from the former destination`() =
        runTest {
            val repository = Repository()
            val pending = CompletableDeferred<Outcome<Board>>()
            repository.detail = { _, _ -> withContext(NonCancellable) { pending.await() } }
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            val selection = async { paging.detail(1) }
            runCurrent()
            paging.open(8)
            pending.complete(Outcome.Success(Board(1, workspaceId = 7, name = "Old")))
            runCurrent()
            assertTrue(selection.await() is Outcome.Failure)
        }

    @Test fun `metadata must match the chosen board and workspace`() =
        runTest {
            val repository = Repository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repository.detail = { _, _ -> Outcome.Success(Board(1, workspaceId = 8, name = "Wrong scope")) }
            assertTrue(paging.detail(1) is Outcome.Failure)
            repository.detail = { _, _ -> Outcome.Success(Board(3, workspaceId = 7, name = "Wrong identity")) }
            assertTrue(paging.detail(1) is Outcome.Failure)
            repository.detail = { _, _ -> Outcome.Success(Board(1, workspaceId = 7, name = "Full detail")) }
            assertTrue(paging.detail(1) is Outcome.Success)
        }

    @Test fun `denied continuation clears rows and repeated stale conflicts stop automatically`() =
        runTest {
            val repository = Repository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            repository.read = { _, _, _ -> Outcome.Failure(AppError.Access("Denied")) }
            paging.loadMore()
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            repository.read = { _, _, _ -> Outcome.Failure(AppError.Conflict("Changed", code = "paging_collection_changed")) }
            paging.retry()
            runCurrent()
            assertEquals(4, repository.reads.size)
            assertTrue(paging.state.value.refreshRequired)
            paging.loadMore()
            runCurrent()
            assertEquals(4, repository.reads.size)
        }

    private class Repository : BoardCatalogRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
        val reads = mutableListOf<Triple<Int, String, String?>>()
        var read: suspend (Int, String, String?) -> Outcome<BoardCatalogPage> = { _, _, cursor ->
            if (cursor == null) page(1) else page(2, cursor = null)
        }
        var detail: suspend (Int, Int) -> Outcome<Board> = { workspace, id ->
            Outcome.Success(Board(id, workspaceId = workspace, name = "Full detail"))
        }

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
            reads += Triple(workspaceId, query, cursor)
            return read(workspaceId, query, cursor)
        }

        override suspend fun metadata(
            workspaceId: Int,
            boardId: Int,
            expectedOwner: CollectionOwner?,
        ): Outcome<Board> {
            assertEquals(collectionOwner.value, expectedOwner)
            return detail(workspaceId, boardId)
        }
    }

    private companion object {
        fun page(
            id: Int,
            cursor: String? = "next",
        ) = Outcome.Success(
            BoardCatalogPage(CollectionPage(listOf(BoardCatalogItem(id, 7, "Board $id", "Preview")), cursor, "v1", 200)),
        )
    }
}
