package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BoardCatalogPagingTest {
    @Test
    fun `server search and counts remain complete and continuation keeps server order`() =
        runTest {
            val repository = FakeBoardCatalog()
            repository.read = { request ->
                if (request.cursor == null) page(listOf(8, 2), "next", total = 90) else page(listOf(2, 3), total = null)
            }
            val paging = BoardCatalogPaging(repository, MutableStateFlow(1), backgroundScope) {}
            runCurrent()
            assertEquals(90, paging.state.value.totalCount)
            assertEquals(110, paging.state.value.allBoardCount)
            paging.loadMore()
            runCurrent()
            assertEquals(
                listOf(8, 2, 3),
                paging.state.value.items
                    .map { it.id },
            )
            assertEquals(90, paging.state.value.totalCount)
            paging.search("Server-only match")
            runCurrent()
            assertEquals("Server-only match", repository.calls.last().query)
            assertEquals(null, repository.calls.last().cursor)
        }

    @Test
    fun `account replacement rejects uncancellable old board response`() =
        runTest {
            val deferred = CompletableDeferred<Outcome<BoardCatalogPage>>()
            val repository = FakeBoardCatalog()
            repository.read = { withContext(NonCancellable) { deferred.await() } }
            val paging = BoardCatalogPaging(repository, MutableStateFlow(1), backgroundScope) {}
            runCurrent()
            repository.read = { page(listOf(20)) }
            repository.collectionOwner.value = CollectionOwner("test", 2, 2, 2)
            runCurrent()
            deferred.complete(page(listOf(10)))
            runCurrent()
            assertEquals(
                listOf(20),
                paging.state.value.items
                    .map { it.id },
            )
        }

    @Test
    fun `workspace switch clears anchor and discarded old query cannot publish`() =
        runTest {
            val repository = FakeBoardCatalog()
            repository.read = { page(listOf(75), "next") }
            val workspace = MutableStateFlow<Int?>(1)
            val paging = BoardCatalogPaging(repository, workspace, backgroundScope) {}
            runCurrent()
            paging.rememberViewport(BoardCatalogViewport(75, 15))
            paging.refresh()
            runCurrent()
            assertEquals(75, repository.calls.last().anchor)
            paging.loadMore()
            runCurrent()
            assertEquals(75, repository.calls.last().anchor)
            workspace.value = 2
            runCurrent()
            assertEquals(2, repository.calls.last().workspaceId)
            assertEquals(null, repository.calls.last().anchor)
            assertEquals(null, paging.state.value.restoreViewport)
        }

    @Test
    fun `stale recovery is bounded and missing anchor requires explicit beginning`() =
        runTest {
            val repository = FakeBoardCatalog()
            repository.read = { page(listOf(75), "next") }
            val paging = BoardCatalogPaging(repository, MutableStateFlow(1), backgroundScope) {}
            runCurrent()
            paging.rememberViewport(BoardCatalogViewport(75, 9))
            repository.read = { Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed")) }
            paging.loadMore()
            runCurrent()
            assertEquals(3, repository.calls.size)
            assertEquals(75, repository.calls.last().anchor)
            assertTrue(paging.state.value.refreshRequired)
            repository.read = { Outcome.Failure(AppError.NotFound("Unavailable")) }
            paging.refresh()
            runCurrent()
            assertTrue(paging.state.value.anchorMissing)
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            repository.read = { page(listOf(1)) }
            paging.beginning()
            runCurrent()
            assertEquals(null, repository.calls.last().anchor)
        }

    @Test
    fun `known deletion clears only the deleted anchor and preserves search`() =
        runTest {
            val repository = FakeBoardCatalog()
            repository.read = { page(listOf(75, 76)) }
            val paging = BoardCatalogPaging(repository, MutableStateFlow(1), backgroundScope) {}
            runCurrent()
            paging.search("Acceptance")
            runCurrent()
            paging.rememberViewport(BoardCatalogViewport(75, 9))
            paging.refresh(excludingBoardId = 76)
            runCurrent()
            assertEquals(75, repository.calls.last().anchor)
            repository.read = { page(emptyList()) }
            paging.refresh(excludingBoardId = 75)
            runCurrent()
            assertEquals(null, repository.calls.last().anchor)
            assertEquals("Acceptance", repository.calls.last().query)
            assertEquals(0, paging.state.value.totalCount)
            assertEquals(null, paging.state.value.error)
        }

    @Test
    fun `permission loss clears all discovery state and global counts`() =
        runTest {
            val repository = FakeBoardCatalog()
            repository.read = { page(listOf(75), "next") }
            val paging = BoardCatalogPaging(repository, MutableStateFlow(1), backgroundScope) {}
            runCurrent()
            repository.read = { Outcome.Failure(AppError.Access("Denied")) }
            paging.loadMore()
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertEquals(null, paging.state.value.totalCount)
            assertEquals(null, paging.state.value.allBoardCount)
        }
}

internal data class BoardCatalogRead(
    val workspaceId: Int,
    val query: String,
    val cursor: String?,
    val anchor: Int?,
)

internal class FakeBoardCatalog : BoardCatalogRepository {
    override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
    val calls = mutableListOf<BoardCatalogRead>()
    var read: suspend (BoardCatalogRead) -> Outcome<BoardCatalogPage> = { page(emptyList()) }

    override suspend fun page(
        workspaceId: Int,
        query: String,
        cursor: String?,
        includeArchived: Boolean,
        anchorBoardId: Int?,
        expectedOwner: CollectionOwner?,
        beforeBoardId: Int?,
    ): Outcome<BoardCatalogPage> {
        val request = BoardCatalogRead(workspaceId, query, cursor, anchorBoardId)
        calls += request
        return read(request)
    }

    override suspend fun metadata(
        workspaceId: Int,
        boardId: Int,
        expectedOwner: CollectionOwner?,
    ): Outcome<Board> = Outcome.Success(Board(boardId, workspaceId = workspaceId, name = "Board $boardId", notes = "Full notes"))
}

private fun page(
    ids: List<Int>,
    cursor: String? = null,
    total: Int? = ids.size,
): Outcome<BoardCatalogPage> =
    Outcome.Success(
        BoardCatalogPage(
            CollectionPage(ids.map { BoardCatalogItem(it, 1, "Board $it", "Preview") }, cursor, "v1", total),
            100,
            10,
        ),
    )
