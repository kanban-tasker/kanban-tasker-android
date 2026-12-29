package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.TagCatalogPage
import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import com.johnsontech.kanbantasker.core.model.TaskTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TagCatalogWindowTest {
    @Test fun `ten thousand rows remain reachable in both directions within one bounded window`() =
        runTest {
            val repository = FakeCatalog(10_000)
            val window = TagCatalogWindow(repository, backgroundScope, {})
            runCurrent()
            window.open(1)
            runCurrent()
            val reached = mutableSetOf<Int>()
            walk(window, false, reached)
            assertEquals((1..10_000).toSet(), reached)
            assertEquals(
                10_000,
                window.state.value.items
                    .last()
                    .id,
            )
            assertFalse(window.state.value.hasMore)
            walk(window, true)
            assertEquals(
                1,
                window.state.value.items
                    .first()
                    .id,
            )
            assertFalse(window.state.value.hasEarlier)
            walk(window, false)
            assertEquals(
                10_000,
                window.state.value.items
                    .last()
                    .id,
            )
            assertTrue(repository.requests.any { it.beforeTagId != null })
            assertTrue(repository.requests.any { it.anchorTagId != null })
        }

    @Test fun `late canceled search and lost owner never restore another generation`() =
        runTest {
            val repository = FakeCatalog(500)
            val window = TagCatalogWindow(repository, backgroundScope, {})
            runCurrent()
            window.open(1)
            runCurrent()
            val held = CompletableDeferred<Outcome<TagCatalogPage>>()
            repository.handler = { withContext(NonCancellable) { held.await() } }
            window.search("old")
            runCurrent()
            repository.handler = null
            window.search("00002")
            runCurrent()
            assertEquals(
                listOf(2),
                window.state.value.items
                    .map { it.id },
            )
            repository.collectionOwner.value = null
            runCurrent()
            held.complete(Outcome.Success(repository.response(TagCatalogQuery())))
            runCurrent()
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            assertFalse(window.state.value.loading)
        }

    @Test fun `rate limit retains rows and honors cooldown before explicit recovery`() =
        runTest {
            val repository = FakeCatalog(500)
            var clock = 1_000L
            val window = TagCatalogWindow(repository, backgroundScope, {}, { clock })
            runCurrent()
            window.open(1)
            runCurrent()
            val retained = window.state.value.items
            repository.handler = { Outcome.Failure(AppError.RateLimited(5_000)) }
            window.more(false)
            runCurrent()
            assertEquals(retained, window.state.value.items)
            val attempts = repository.requests.size
            window.refresh()
            runCurrent()
            assertEquals(attempts, repository.requests.size)
            clock += 5_000
            repository.handler = null
            window.refresh()
            runCurrent()
            assertEquals(attempts + 1, repository.requests.size)
            assertEquals(null, window.state.value.error)
        }

    @Test fun `unsafe eviction leaves the visible row and does not grow retained state`() {
        val rows = (1..350).map(::tag)
        assertEquals(null, TagCatalogWindowPlan.retain(rows, null, false))
        val retained = requireNotNull(TagCatalogWindowPlan.retain(rows, 20, false))
        assertEquals(300, retained.size)
        assertTrue(retained.any { it.id == 20 })
    }

    @Test fun `revision drift performs one anchored read rebase without mixing rows`() =
        runTest {
            val repository = FakeCatalog(500)
            val window = TagCatalogWindow(repository, backgroundScope, {})
            runCurrent()
            window.open(1)
            runCurrent()
            window.rememberViewport(20)
            repository.version = "2"
            window.more(false)
            runCurrent()
            assertEquals(3, repository.requests.size)
            assertEquals(20, repository.requests.last().anchorTagId)
            assertEquals("2", window.state.value.collectionVersion)
            assertEquals(
                20,
                window.state.value.items
                    .first()
                    .id,
            )
            assertEquals(null, window.state.value.error)
        }

    @Test fun `missing anchor retains rows until one unanchored authority read finishes`() =
        runTest {
            val repository = FakeCatalog(500)
            val window = TagCatalogWindow(repository, backgroundScope, {})
            runCurrent()
            window.open(1)
            runCurrent()
            window.rememberViewport(20)
            val retained = window.state.value.items
            val recovery = CompletableDeferred<Outcome<TagCatalogPage>>()
            repository.handler = {
                if (repository.requests.last().anchorTagId != null) Outcome.Failure(AppError.NotFound()) else recovery.await()
            }
            window.refresh()
            runCurrent()
            assertEquals(retained, window.state.value.items)
            assertEquals(null, repository.requests.last().anchorTagId)
            recovery.complete(Outcome.Success(repository.response(TagCatalogQuery())))
            runCurrent()
            assertEquals(3, repository.requests.size)
            assertEquals(null, window.state.value.error)
            repository.handler = { Outcome.Failure(AppError.NotFound()) }
            window.refresh()
            runCurrent()
            assertTrue(
                window.state.value.items
                    .isEmpty(),
            )
            assertTrue(window.state.value.error is AppError.NotFound)
        }

    private class FakeCatalog(
        count: Int,
    ) : TagCatalogRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("local", 1, 1, 1))
        private val rows = (1..count).map(::tag)
        val requests = mutableListOf<TagCatalogQuery>()
        var handler: (suspend () -> Outcome<TagCatalogPage>)? = null
        var version = "1"

        override suspend fun page(
            workspaceId: Int,
            query: TagCatalogQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<TagCatalogPage> {
            requests += query
            return handler?.invoke() ?: Outcome.Success(response(query))
        }

        fun response(query: TagCatalogQuery): TagCatalogPage {
            val filtered = rows.filter { query.query in it.name }
            val before = query.beforeTagId?.let { id -> filtered.indexOfFirst { it.id == id } }
            val start =
                when {
                    before != null -> (before - 50).coerceAtLeast(0)
                    query.cursor != null -> requireNotNull(query.cursor).toInt()
                    query.anchorTagId != null -> filtered.indexOfFirst { it.id == query.anchorTagId }.coerceAtLeast(0)
                    else -> 0
                }
            val end = if (before != null) before else minOf(start + 50, filtered.size)
            val next = nextCursor(before, start, end, filtered.size)
            return TagCatalogPage(
                CollectionPage(filtered.subList(start, end), next, version, filtered.size),
                query.anchorTagId != null || before != null,
            )
        }

        private fun nextCursor(
            before: Int?,
            start: Int,
            end: Int,
            count: Int,
        ): String? =
            if (before != null) {
                if (start > 0) start.toString() else null
            } else if (end < count) {
                end.toString()
            } else {
                null
            }
    }

    private fun TestScope.walk(
        window: TagCatalogWindow,
        preceding: Boolean,
        reached: MutableSet<Int>? = null,
    ) {
        repeat(220) {
            val state = window.state.value
            reached?.addAll(state.items.map { it.id })
            assertTrue(state.items.size <= 300)
            val visible = if (preceding) state.items.first() else state.items.takeLast(8).first()
            window.rememberViewport(visible.id)
            window.more(preceding)
            runCurrent()
        }
    }

    private companion object {
        fun tag(id: Int) = TaskTag(id, 1, "Tag ${id.toString().padStart(5, '0')}", colorHex = "#336699")
    }
}
