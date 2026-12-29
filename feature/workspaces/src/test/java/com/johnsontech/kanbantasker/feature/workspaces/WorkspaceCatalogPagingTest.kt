package com.johnsontech.kanbantasker.feature.workspaces

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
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
class WorkspaceCatalogPagingTest {
    @Test
    fun `refresh retains deep anchor through continuation and start resets it`() =
        runTest {
            val repo = FakeWorkspaceCatalog()
            repo.read = { _, _ -> page(listOf(75, 76), "next", 200, anchored = repo.anchors.last() != null) }
            val paging = WorkspaceCatalogPaging(repo, backgroundScope) {}
            runCurrent()
            paging.rememberViewport(WorkspaceViewport(75, 18))
            paging.refresh()
            runCurrent()
            assertEquals(75, repo.anchors.last())
            assertEquals(WorkspaceViewport(75, 18), paging.state.value.restoreViewport)
            assertEquals(listOf(75), repo.beforeCalls)
            assertEquals(repo.calls.size + repo.beforeCalls.size, repo.allCalls)
            assertTrue(paging.state.value.isAnchoredWindow)
            val restore = paging.state.value.restoreGeneration
            repo.read = { _, _ -> page(listOf(77), null, null, anchored = true) }
            paging.loadMore()
            runCurrent()
            assertEquals(75, repo.anchors.last())
            assertEquals(restore, paging.state.value.restoreGeneration)
            assertEquals(200, paging.state.value.totalCount)
            repo.read = { _, _ -> page(listOf(1)) }
            paging.startOfList()
            runCurrent()
            assertEquals(null, repo.anchors.last())
            assertEquals(null, paging.state.value.restoreViewport)
        }

    @Test
    fun `missing deep anchor is explicit and query change never reuses it`() =
        runTest {
            val repo = FakeWorkspaceCatalog()
            repo.read = { _, _ -> page(listOf(75)) }
            val paging = WorkspaceCatalogPaging(repo, backgroundScope) {}
            runCurrent()
            paging.rememberViewport(WorkspaceViewport(75, 10))
            repo.read = { _, _ -> Outcome.Failure(AppError.NotFound("Workspace unavailable")) }
            paging.refresh()
            runCurrent()
            assertTrue(paging.state.value.anchorMissing)
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertEquals(2, repo.calls.size)
            repo.read = { _, _ -> page(listOf(90)) }
            paging.search("New query")
            runCurrent()
            assertEquals(null, repo.anchors.last())
            assertEquals(null, paging.state.value.restoreViewport)
        }

    @Test
    fun `stale continuation restores latest visible row once not the old page start`() =
        runTest {
            val repo = FakeWorkspaceCatalog()
            repo.read = { _, _ -> page(listOf(75, 76), "next", 200) }
            val paging = WorkspaceCatalogPaging(repo, backgroundScope) {}
            runCurrent()
            paging.rememberViewport(WorkspaceViewport(76, 9))
            repo.read = { _, cursor ->
                if (cursor != null) {
                    Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed"))
                } else {
                    page(listOf(76, 77), "second", 201, anchored = true)
                }
            }
            paging.loadMore()
            runCurrent()
            assertEquals(listOf(null, null, 76), repo.anchors)
            assertEquals(WorkspaceViewport(76, 9), paging.state.value.restoreViewport)
            assertEquals(201, paging.state.value.totalCount)
            assertEquals(listOf(76), repo.beforeCalls)
            assertEquals(repo.calls.size + 1, repo.allCalls)
            paging.loadMore()
            runCurrent()
            assertEquals(4, repo.calls.size)
            assertTrue(paging.state.value.refreshRequired)
        }

    @Test
    fun `pages preserve server order deduplicate and retain full total`() =
        runTest {
            val repo = FakeWorkspaceCatalog()
            repo.read = { _, cursor -> if (cursor == null) page(listOf(3, 1), "next", 100) else page(listOf(1, 2), null, null) }
            val paging = WorkspaceCatalogPaging(repo, backgroundScope) {}
            runCurrent()
            assertEquals(100, paging.state.value.totalCount)
            paging.loadMore()
            runCurrent()
            assertEquals(
                listOf(3, 1, 2),
                paging.state.value.items
                    .map { it.id },
            )
            assertEquals(100, paging.state.value.totalCount)
        }

    @Test
    fun `stale page refresh is bounded and denial removes rows and total`() =
        runTest {
            val repo = FakeWorkspaceCatalog()
            repo.read = { _, _ -> page(listOf(1), "next", 90) }
            val paging = WorkspaceCatalogPaging(repo, backgroundScope) {}
            runCurrent()
            repo.read = { _, _ -> Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed")) }
            paging.loadMore()
            runCurrent()
            assertEquals(3, repo.calls.size)
            assertTrue(paging.state.value.refreshRequired)
            paging.loadMore()
            runCurrent()
            assertEquals(3, repo.calls.size)
            repo.read = { _, _ -> Outcome.Failure(AppError.Access("Denied")) }
            paging.refresh()
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertEquals(null, paging.state.value.totalCount)
        }

    @Test
    fun `query change ignores late uncancellable previous response`() =
        runTest {
            val deferred = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            val repo = FakeWorkspaceCatalog()
            repo.read = { query, _ -> if (query.isEmpty()) withContext(NonCancellable) { deferred.await() } else page(listOf(8)) }
            val paging = WorkspaceCatalogPaging(repo, backgroundScope) {}
            runCurrent()
            paging.search("Server search")
            runCurrent()
            deferred.complete(page(listOf(1)))
            runCurrent()
            assertEquals(
                listOf(8),
                paging.state.value.items
                    .map { it.id },
            )
            assertEquals("Server search", repo.calls.last().first)
        }

    @Test
    fun `owner loss clears all rows and prevents late republish`() =
        runTest {
            val deferred = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            val repo = FakeWorkspaceCatalog()
            repo.read = { _, _ -> withContext(NonCancellable) { deferred.await() } }
            val paging = WorkspaceCatalogPaging(repo, backgroundScope) {}
            runCurrent()
            repo.collectionOwner.value = null
            runCurrent()
            deferred.complete(page(listOf(1)))
            runCurrent()
            assertTrue(
                paging.state.value.items
                    .isEmpty(),
            )
            assertEquals(null, paging.state.value.totalCount)
        }
}

internal class FakeWorkspaceCatalog : WorkspaceCatalogRepository {
    override suspend fun metadata(
        workspaceId: Int,
        expectedOwner: CollectionOwner?,
    ): Outcome<Workspace> = error("Not used by page-only tests")

    override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
    val calls = mutableListOf<Pair<String, String?>>()
    val anchors = mutableListOf<Int?>()
    val beforeCalls = mutableListOf<Int>()
    var allCalls = 0
    private var canonical: WorkspaceCatalogPage? = null
    var read: suspend (String, String?) -> Outcome<WorkspaceCatalogPage> = { _, _ -> page(emptyList()) }

    override suspend fun page(
        query: WorkspaceCatalogQuery,
        expectedOwner: CollectionOwner?,
    ): Outcome<WorkspaceCatalogPage> {
        allCalls++
        val beforeWorkspaceId = query.beforeWorkspaceId
        if (beforeWorkspaceId != null) {
            beforeCalls += beforeWorkspaceId
            val previous = checkNotNull(canonical)
            return Outcome.Success(
                previous.copy(page = previous.page.copy(items = emptyList(), nextCursor = null), isAnchoredWindow = true),
            )
        }
        calls += query.query to query.cursor
        anchors += query.anchorWorkspaceId
        return read(query.query, query.cursor).also { result ->
            if (result is Outcome.Success && result.value.page.totalCount != null) canonical = result.value
        }
    }
}

private fun page(
    ids: List<Int>,
    cursor: String? = null,
    total: Int? = ids.size,
    anchored: Boolean = false,
): Outcome<WorkspaceCatalogPage> =
    Outcome.Success(
        WorkspaceCatalogPage(CollectionPage(ids.map { Workspace(it, "Workspace $it") }, cursor, "v1", total), total, 0, anchored),
    )
