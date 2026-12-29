package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ColumnChoicePagingTest {
    private val repository = FakeColumnCatalog()

    @Test fun `opening for previous owner cannot dispatch through newly observed account`() =
        runTest {
            val paging = ColumnChoicePaging(repository, backgroundScope)
            runCurrent()
            val original = requireNotNull(repository.collectionOwner.value)
            repository.collectionOwner.value = original.copy(accountId = 2)
            runCurrent()
            paging.open(1, 2, original)
            runCurrent()
            assertTrue(paging.state.value.error is AppError.Authentication)
            assertTrue(repository.calls.isEmpty())
        }

    @Test fun `overlength search preserves full draft and cannot dispatch truncated retry`() =
        runTest {
            val paging = ColumnChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(1, 2)
            runCurrent()
            val query = "x".repeat(501)
            paging.search(query)
            paging.retry()
            paging.loadMore()
            runCurrent()
            assertEquals(query, paging.state.value.query)
            assertTrue(paging.state.value.error is AppError.Validation)
            assertFalse(paging.state.value.loading)
            assertEquals(1, repository.calls.size)
            repository.read = { _, _, searched, _ ->
                assertEquals("corrected", searched)
                page(9)
            }
            paging.search("corrected")
            runCurrent()
            assertEquals(2, repository.calls.size)
        }

    @Test fun `opens only requested destination and retains complete totals while continuing`() =
        runTest {
            val model = ColumnChoicePaging(repository, backgroundScope)
            runCurrent()
            assertTrue(repository.calls.isEmpty())
            repository.read = { _, _, _, cursor -> if (cursor == null) page(8, "more", 400) else page(9) }
            model.open(1, 2)
            runCurrent()
            model.loadMore()
            runCurrent()
            assertEquals(
                listOf(8, 9),
                model.state.value.items
                    .map { it.id },
            )
            assertEquals(400, model.state.value.totalCount)
            assertFalse(model.state.value.hasMore)
            assertTrue(repository.calls.all { it.first == 1 && it.second == 2 })
        }

    @Test fun `late exact detail cannot cross same-account replacement`() =
        runTest {
            val pending = CompletableDeferred<Outcome<KanbanColumn>>()
            repository.lookup = { _, _, _ -> pending.await() }
            val model = ColumnChoicePaging(repository, backgroundScope)
            runCurrent()
            model.open(1, 2)
            runCurrent()
            val selecting = async { model.detail(8) }
            runCurrent()
            repository.collectionOwner.value = CollectionOwner("local", 1, 2, 1)
            runCurrent()
            pending.complete(Outcome.Success(column(8)))
            assertTrue(selecting.await() is Outcome.Failure)
            assertTrue(
                model.state.value.items
                    .isEmpty(),
            )
        }

    @Test fun `selection reauthorizes and rejects removal archive and foreign identity`() =
        runTest {
            val model = ColumnChoicePaging(repository, backgroundScope)
            runCurrent()
            model.open(1, 2)
            runCurrent()
            for (invalid in listOf(column(8).copy(isArchive = true), column(8).copy(boardId = 3), column(9))) {
                repository.lookup = { _, _, _ -> Outcome.Success(invalid) }
                assertTrue(model.detail(8) is Outcome.Failure)
            }
            repository.lookup = { _, _, _ -> Outcome.Failure(AppError.NotFound()) }
            assertTrue(model.detail(8) is Outcome.Failure)
            assertTrue(
                model.state.value.items
                    .isEmpty(),
            )
        }

    @Test fun `search cancels old query and close rejects late results`() =
        runTest {
            val pending = CompletableDeferred<Outcome<CollectionPage<KanbanColumn>>>()
            repository.read = { _, _, query, _ -> if (query == "") pending.await() else page(80) }
            val model = ColumnChoicePaging(repository, backgroundScope)
            runCurrent()
            model.open(1, 2)
            runCurrent()
            model.search("remote")
            runCurrent()
            assertEquals(
                listOf(80),
                model.state.value.items
                    .map { it.id },
            )
            model.close()
            pending.complete(page(8))
            runCurrent()
            assertTrue(
                model.state.value.items
                    .isEmpty(),
            )
            assertFalse(model.state.value.loading)
        }

    @Test fun `repeated cursor and repeated stale conflict stop automatic traversal`() =
        runTest {
            repository.read = { _, _, _, _ -> page(8, "same", 10) }
            val model = ColumnChoicePaging(repository, backgroundScope)
            runCurrent()
            model.open(1, 2)
            runCurrent()
            model.loadMore()
            runCurrent()
            assertTrue(model.state.value.refreshRequired)
            repository.read = { _, _, _, _ -> Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed")) }
            model.retry()
            runCurrent()
            assertTrue(model.state.value.refreshRequired)
            assertEquals(4, repository.calls.size)
        }

    private class FakeColumnCatalog : ColumnCatalogRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("local", 1, 1, 1))
        val calls = mutableListOf<Pair<Int, Int>>()
        var read: suspend (Int, Int, String, String?) -> Outcome<CollectionPage<KanbanColumn>> = { _, _, _, _ -> page(8) }
        var lookup: suspend (Int, Int, Int) -> Outcome<KanbanColumn> = { _, _, id -> Outcome.Success(column(id)) }

        override suspend fun page(
            workspaceId: Int,
            boardId: Int,
            query: String,
            cursor: String?,
            expectedOwner: CollectionOwner?,
        ): Outcome<CollectionPage<KanbanColumn>> {
            assertEquals(collectionOwner.value, expectedOwner)
            calls += workspaceId to boardId
            return read(workspaceId, boardId, query, cursor)
        }

        override suspend fun detail(
            workspaceId: Int,
            boardId: Int,
            columnId: Int,
            expectedOwner: CollectionOwner?,
        ): Outcome<KanbanColumn> {
            assertEquals(collectionOwner.value, expectedOwner)
            return lookup(workspaceId, boardId, columnId)
        }

        override suspend fun named(
            workspaceId: Int,
            boardId: Int,
            name: String,
            expectedOwner: CollectionOwner?,
        ): Outcome<KanbanColumn?> = error("Not used")
    }

    companion object {
        private fun column(id: Int) = KanbanColumn(id, 2, "Column $id", id)

        private fun page(
            id: Int,
            cursor: String? = null,
            total: Int? = 1,
        ) = Outcome.Success(CollectionPage(listOf(column(id)), cursor, "v1", total))
    }
}
