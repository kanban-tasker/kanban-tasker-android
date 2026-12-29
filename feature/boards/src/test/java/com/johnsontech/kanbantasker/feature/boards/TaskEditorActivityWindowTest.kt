package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskActivityRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskActivityPage
import com.johnsontech.kanbantasker.core.model.TaskActivityPageQuery
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TaskEditorActivityWindowTest {
    private val actor = CollectionOwner("test", 17, 1, 1)

    @Test
    fun `thousand activity entries preserve newest first order and whole count in bounded reverse traversal`() =
        runTest {
            val reader = mockk<TaskActivityRepository>()
            coEvery { reader.page(actor, any()) } answers { page(secondArg()) }
            val window = TaskEditorActivityWindow(reader, store(), backgroundScope)
            window.bind(actor, 0)
            runCurrent()
            var requests = 0
            while (window.state.hasMore && requests++ < 50) {
                window.more(false, window.state.identity)
                runCurrent()
                assertTrue(window.state.items.size <= 300)
                assertEquals(1000, window.state.totalCount)
                assertEquals(
                    window.state.items
                        .map(TaskActivityEntry::id)
                        .sortedDescending(),
                    window.state.items.map(TaskActivityEntry::id),
                )
            }
            assertEquals(
                1,
                window.state.items
                    .last()
                    .id,
            )
            assertFalse(window.state.hasMore)
            requests = 0
            while (window.state.hasEarlier && requests++ < 50) {
                window.more(true, window.state.identity)
                runCurrent()
                assertTrue(window.state.items.size <= 300)
            }
            assertEquals(
                1000,
                window.state.items
                    .first()
                    .id,
            )
            assertFalse(window.state.hasEarlier)
        }

    @Test
    fun `retired owner cannot publish a held activity page`() =
        runTest {
            val reader = mockk<TaskActivityRepository>()
            val held = CompletableDeferred<Outcome<TaskActivityPage>>()
            coEvery { reader.page(actor, any()) } coAnswers { withContext(NonCancellable) { held.await() } }
            val window = TaskEditorActivityWindow(reader, store(), backgroundScope)
            window.bind(actor, 0)
            runCurrent()
            window.bind(null)
            held.complete(page(TaskActivityPageQuery(9, 41)))
            runCurrent()
            assertTrue(window.state.items.isEmpty())
            assertFalse(window.admits(1000))
        }

    private fun store() =
        TaskEditorStateStore().also {
            it.replace(
                TaskEditorUiState(
                    workspaceId = 9,
                    boardId = 3,
                    taskId = 41,
                    task = KanbanTask(41, 3, "Task", category = "To Do"),
                    catalogs = TaskEditorCatalogState(owner = actor),
                ),
            )
        }

    private fun page(query: TaskActivityPageQuery): Outcome<TaskActivityPage> {
        val all =
            (1000 downTo 1).map {
                TaskActivityEntry(
                    it,
                    41,
                    17,
                    "Author",
                    "Entry $it",
                    InstantValue(Instant.EPOCH.plusSeconds(it.toLong())),
                )
            }
        val values =
            when {
                query.beforeActivityId != null -> all.filter { it.id > requireNotNull(query.beforeActivityId) }.takeLast(50)
                query.cursor != null -> all.drop(requireNotNull(query.cursor).toInt()).take(50)
                query.anchorActivityId != null -> all.drop(1000 - requireNotNull(query.anchorActivityId)).take(50)
                else -> all.take(50)
            }
        val next =
            values
                .lastOrNull()
                ?.id
                ?.takeIf { it > 1 }
                ?.let { (1001 - it).toString() }
        val total = 1000.takeIf { query.cursor == null }
        return Outcome.Success(TaskActivityPage(CollectionPage(values, next, "revision", total), query.anchorActivityId != null))
    }
}
