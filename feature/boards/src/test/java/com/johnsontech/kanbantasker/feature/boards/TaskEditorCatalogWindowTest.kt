package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPageQuery
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.TagCatalogPage
import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import com.johnsontech.kanbantasker.core.model.TaskTag
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorCatalogWindowTest {
    private val owner = CollectionOwner("test", 17, 1, 1)
    private val columns = mockk<ColumnCatalogRepository>()
    private val tags = mockk<TagCatalogRepository>()

    @Test
    fun `configured columns traverse one thousand real identities in both directions under row ceiling`() =
        runTest {
            coEvery { columns.window(9, 3, any(), owner) } answers { columnPage(thirdArg()) }
            val window = TaskEditorColumnWindow(columns, backgroundScope, {}, { error("Unexpected denial: $it") })
            window.bind(owner, 9, 3)
            window.search("")
            runCurrent()
            val seen = mutableSetOf<Int>()
            while (true) {
                val state = window.state
                seen.addAll(state.items.map { it.id })
                assertTrue(state.items.size <= 300)
                assertEquals(1000, state.totalCount)
                assertTrue(state.items.zipWithNext().all { (left, right) -> left.id < right.id })
                if (!state.hasMore) break
                window.observe(EditorCatalogViewport(state.items.last().id, 7, state.generation, state.publication))
                window.more(false)
                runCurrent()
                assertEquals(null, window.state.error)
            }
            assertEquals((1..1000).toSet(), seen)
            val reverse = mutableSetOf<Int>()
            while (true) {
                val state = window.state
                reverse.addAll(state.items.map { it.id })
                assertTrue(state.items.size <= 300)
                if (!state.hasEarlier) break
                window.observe(EditorCatalogViewport(state.items.first().id, 11, state.generation, state.publication))
                window.more(true)
                runCurrent()
                assertEquals(null, window.state.error)
            }
            assertEquals((1..1000).toSet(), reverse)
        }

    @Test
    fun `tag discovery retains selected names externally while evicting one thousand rows reversibly`() =
        runTest {
            coEvery { tags.page(9, any(), owner) } answers { tagPage(secondArg()) }
            val window = TaskEditorTagWindow(tags, backgroundScope, {}, { error("Unexpected denial: $it") })
            window.bind(owner, 9)
            window.search("")
            runCurrent()
            val seen = mutableSetOf<Int>()
            while (true) {
                val state = window.state
                seen.addAll(state.items.map { it.id })
                assertTrue(state.items.size <= 300)
                assertEquals(1000, state.totalCount)
                if (!state.hasMore) break
                window.observe(EditorCatalogViewport(state.items.last().id, 9, state.generation, state.publication))
                window.more(false)
                runCurrent()
                assertEquals(null, window.state.error)
            }
            assertEquals((1..1000).toSet(), seen)
            val reverse = mutableSetOf<Int>()
            while (true) {
                val state = window.state
                reverse.addAll(state.items.map { it.id })
                if (!state.hasEarlier) break
                window.observe(EditorCatalogViewport(state.items.first().id, 9, state.generation, state.publication))
                window.more(true)
                runCurrent()
                assertEquals(null, window.state.error)
            }
            assertEquals((1..1000).toSet(), reverse)
        }

    @Test
    fun `held column response cannot publish after editor binding replacement`() =
        runTest {
            val held = CompletableDeferred<Outcome<ConfiguredColumnPage>>()
            coEvery { columns.window(9, 3, any(), owner) } coAnswers { withContext(NonCancellable) { held.await() } }
            val window = TaskEditorColumnWindow(columns, backgroundScope, {}, {})
            window.bind(owner, 9, 3)
            window.search("")
            runCurrent()
            window.bind(owner, 9, 4)
            held.complete(columnPage(ConfiguredColumnPageQuery()))
            runCurrent()
            assertTrue(window.state.items.isEmpty())
            assertFalse(window.state.loaded)
        }

    @Test
    fun `denial retires tag rows and stale row callbacks while bounded retry respects cooldown`() =
        runTest {
            var now = 0L
            var denied: AppError? = null
            coEvery { tags.page(9, any(), owner) } returns tagPage(TagCatalogQuery())
            val window = TaskEditorTagWindow(tags, backgroundScope, {}, { denied = it }, { now })
            window.bind(owner, 9)
            window.search("")
            runCurrent()
            val visible = window.state
            coEvery { tags.page(9, any(), owner) } returns Outcome.Failure(AppError.RateLimited(retryAfterMillis = 5000, message = "Wait"))
            window.refresh()
            runCurrent()
            window.refresh()
            runCurrent()
            coVerify(exactly = 2) { tags.page(9, any(), owner) }
            assertFalse(window.admits(visible.generation, visible.publication, 1))
            now = 5001
            coEvery { tags.page(9, any(), owner) } returns Outcome.Failure(AppError.Access("Denied"))
            window.refresh()
            runCurrent()
            assertTrue(window.state.items.isEmpty())
            assertTrue(denied is AppError.Access)
        }

    private fun columnPage(query: ConfiguredColumnPageQuery): Outcome<ConfiguredColumnPage> {
        val ids = pageIds(query.cursor, query.anchorColumnId, query.beforeColumnId)
        val items = ids.map { KanbanColumn(it, 3, "Column $it", it) }
        return Outcome.Success(
            ConfiguredColumnPage(
                CollectionPage(items, continuation(ids, query.beforeColumnId), "columns", 1000),
                query.anchorColumnId != null || query.beforeColumnId != null,
            ),
        )
    }

    private fun tagPage(query: TagCatalogQuery): Outcome<TagCatalogPage> {
        val ids = pageIds(query.cursor, query.anchorTagId, query.beforeTagId)
        val items = ids.map { TaskTag(it, 9, "Tag ${it.toString().padStart(4, '0')}", colorHex = "#2563EB") }
        return Outcome.Success(
            TagCatalogPage(
                CollectionPage(items, continuation(ids, query.beforeTagId), "tags", 1000),
                query.anchorTagId != null || query.beforeTagId != null,
            ),
        )
    }

    private fun pageIds(
        cursor: String?,
        anchor: Int?,
        before: Int?,
    ): List<Int> = if (before != null) (1 until before).toList().takeLast(50) else ((cursor?.toIntOrNull() ?: anchor ?: 1)..1000).take(50)

    private fun continuation(
        ids: List<Int>,
        before: Int?,
    ): String? =
        if (before != null) {
            ids.first().takeIf { it > 1 }?.toString()
        } else {
            ids
                .last()
                .takeIf { it < 1000 }
                ?.plus(1)
                ?.toString()
        }
}
