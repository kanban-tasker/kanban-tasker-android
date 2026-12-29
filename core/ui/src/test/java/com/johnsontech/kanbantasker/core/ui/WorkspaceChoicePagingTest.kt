package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceArchiveFilter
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
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WorkspaceChoicePagingTest {
    @Test fun `closed picker does not fetch and open only loads one page`() =
        runTest {
            val repository = Repository()
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            assertEquals(0, repository.reads.size)
            paging.open()
            runCurrent()
            assertEquals(1, repository.reads.size)
            assertEquals(200, paging.state.value.totalCount)
            assertTrue(paging.state.value.hasMore)
            paging.loadMore()
            runCurrent()
            assertEquals(listOf(null, "next"), repository.reads.map { it.second })
            assertEquals(
                listOf(1, 2),
                paging.state.value.items
                    .map { it.id },
            )
        }

    @Test fun `replacement owner rejects late page and resets query`() =
        runTest {
            val repository = Repository()
            val pending = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            repository.read = { _, _ -> withContext(NonCancellable) { pending.await() } }
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            repository.collectionOwner.value = null
            runCurrent()
            pending.complete(page(99))
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertFalse(paging.state.value.loading)
        }

    @Test fun `server search resets cursor and does not filter loaded rows locally`() =
        runTest {
            val repository = Repository()
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            repository.read = { query, cursor ->
                assertEquals("outside first page", query)
                assertEquals(null, cursor)
                page(800, cursor = null, total = 1)
            }
            paging.search("outside first page")
            runCurrent()
            assertEquals(
                listOf(800),
                paging.state.value.items
                    .map { it.id },
            )
            assertEquals(1, paging.state.value.totalCount)
        }

    @Test fun `stale collection refreshes once then requires explicit action`() =
        runTest {
            val repository = Repository()
            repository.read = { _, _ -> Outcome.Failure(AppError.Conflict("Changed", code = "paging_collection_changed")) }
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            assertEquals(2, repository.reads.size)
            assertTrue(paging.state.value.refreshRequired)
            paging.loadMore()
            runCurrent()
            assertEquals(2, repository.reads.size)
        }

    @Test fun `permission loss clears loaded rows and continuation`() =
        runTest {
            val repository = Repository()
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            repository.read = { _, _ -> Outcome.Failure(AppError.Access("No access")) }
            paging.loadMore()
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertFalse(paging.state.value.hasMore)
        }

    @Test fun `overlong search keeps the draft and blocks reads until corrected`() =
        runTest {
            val repository = Repository()
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            val draft = "x".repeat(501)
            paging.search(draft)
            paging.retry()
            paging.loadMore()
            runCurrent()
            assertEquals(draft, paging.state.value.query)
            assertTrue(paging.state.value.error is AppError.Validation)
            assertEquals(1, repository.reads.size)
            paging.search("valid")
            runCurrent()
            assertEquals(2, repository.reads.size)
        }

    @Test fun `same account new session generation rejects old picker results`() =
        runTest {
            val repository = Repository()
            val pending = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            repository.read = { _, _ -> withContext(NonCancellable) { pending.await() } }
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            repository.read = { _, _ -> page(2, cursor = null, total = 1) }
            repository.collectionOwner.value = CollectionOwner("test", 1, 2, 1)
            runCurrent()
            pending.complete(page(99))
            runCurrent()
            assertEquals(
                listOf(2),
                paging.state.value.items
                    .map { it.id },
            )
        }

    @Test fun `late query response cannot replace newer search results`() =
        runTest {
            val repository = Repository()
            val pending = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            repository.read = { _, _ -> withContext(NonCancellable) { pending.await() } }
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            repository.read = { _, _ -> page(5, cursor = null, total = 1) }
            paging.search("new query")
            runCurrent()
            pending.complete(page(99))
            runCurrent()
            assertEquals("new query", paging.state.value.query)
            assertEquals(
                listOf(5),
                paging.state.value.items
                    .map { it.id },
            )
        }

    @Test fun `closing the picker rejects a response even when transport ignores cancellation`() =
        runTest {
            val repository = Repository()
            val pending = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            repository.read = { _, _ -> withContext(NonCancellable) { pending.await() } }
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            paging.close()
            pending.complete(page(99))
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertFalse(paging.state.value.loading)
        }

    @Test fun `repeated continuation cursor cannot loop or append an invalid page`() =
        runTest {
            val repository = Repository()
            repository.read = { _, cursor -> page(if (cursor == null) 1 else 2) }
            val paging = WorkspaceChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open()
            runCurrent()
            paging.loadMore()
            runCurrent()
            assertEquals(
                listOf(1),
                paging.state.value.items
                    .map { it.id },
            )
            assertTrue(paging.state.value.refreshRequired)
            paging.loadMore()
            runCurrent()
            assertEquals(2, repository.reads.size)
        }

    private class Repository : WorkspaceCatalogRepository {
        override suspend fun metadata(
            workspaceId: Int,
            expectedOwner: CollectionOwner?,
        ): Outcome<Workspace> = error("Not used by page-only tests")

        override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
        val reads = mutableListOf<Pair<String, String?>>()
        var read: suspend (String, String?) -> Outcome<WorkspaceCatalogPage> = { _, cursor ->
            if (cursor == null) page(1) else page(2, cursor = null)
        }

        override suspend fun page(
            query: WorkspaceCatalogQuery,
            expectedOwner: CollectionOwner?,
        ): Outcome<WorkspaceCatalogPage> {
            assertEquals(WorkspaceArchiveFilter.ACTIVE, query.archive)
            assertEquals(collectionOwner.value, expectedOwner)
            reads += query.query to query.cursor
            return read(query.query, query.cursor)
        }
    }

    private companion object {
        fun page(
            id: Int,
            cursor: String? = "next",
            total: Int = 200,
        ) = Outcome.Success(
            WorkspaceCatalogPage(CollectionPage(listOf(Workspace(id, "Workspace $id")), cursor, "v1", total), total, 0),
        )
    }
}
