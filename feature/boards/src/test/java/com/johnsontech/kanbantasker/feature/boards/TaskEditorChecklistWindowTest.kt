package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskChecklistPage
import com.johnsontech.kanbantasker.core.model.TaskChecklistPageQuery
import com.johnsontech.kanbantasker.core.model.TaskStep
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

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TaskEditorChecklistWindowTest {
    private val actor = CollectionOwner("test", 17, 1, 1)

    @Test
    fun `anchored refresh of the complete checklist does not offer earlier rows`() =
        runTest {
            val reader = mockk<TaskChecklistRepository>()
            val step = TaskStep(11, 41, "Only step", true, 0)
            coEvery { reader.page(actor, any()) } returns
                Outcome.Success(TaskChecklistPage(CollectionPage(listOf(step), null, "revision", 1), 1, true))
            val store = store()
            val window = TaskEditorChecklistWindow(reader, store, backgroundScope)
            window.bind(actor, store.generation.current())
            runCurrent()
            window.refresh(step.id)
            runCurrent()
            assertEquals(listOf(step), window.state.items)
            assertFalse(window.state.hasEarlier)
            assertFalse(window.state.hasMore)
        }

    @Test
    fun `thousand steps traverse both directions with whole counts and bounded retention`() =
        runTest {
            val reader = mockk<TaskChecklistRepository>()
            coEvery { reader.page(actor, any()) } answers { page(secondArg()) }
            val store = store()
            val window = TaskEditorChecklistWindow(reader, store, backgroundScope)
            window.bind(actor, store.generation.current())
            runCurrent()
            var requests = 0
            while (window.state.hasMore && requests++ < 50) {
                window.more(false, window.state.identity)
                runCurrent()
                assertTrue(window.state.items.size <= 300)
                assertEquals(1000, window.state.totalCount)
                assertEquals(500, window.state.completedCount)
            }
            assertEquals(
                1000,
                window.state.items
                    .last()
                    .id,
            )
            assertFalse(window.state.hasMore)
            assertTrue(window.state.hasEarlier)
            requests = 0
            while (window.state.hasEarlier && requests++ < 50) {
                window.more(true, window.state.identity)
                runCurrent()
                assertTrue(window.state.items.size <= 300)
                assertEquals(
                    window.state.items
                        .map(TaskStep::id)
                        .sorted(),
                    window.state.items.map(TaskStep::id),
                )
            }
            assertEquals(
                1,
                window.state.items
                    .first()
                    .id,
            )
            assertFalse(window.state.hasEarlier)
        }

    @Test
    fun `retired owner cannot publish a held read or admit a previous row`() =
        runTest {
            val reader = mockk<TaskChecklistRepository>()
            val held = CompletableDeferred<Outcome<TaskChecklistPage>>()
            coEvery { reader.page(actor, any()) } coAnswers { withContext(NonCancellable) { held.await() } }
            val store = store()
            val window = TaskEditorChecklistWindow(reader, store, backgroundScope)
            window.bind(actor, store.generation.current())
            runCurrent()
            val retired = window.state.identity
            window.bind(null)
            held.complete(page(TaskChecklistPageQuery(9, 41)))
            runCurrent()
            assertTrue(window.state.items.isEmpty())
            assertFalse(window.admits(1, retired))
        }

    @Test
    fun `access denial retires rows counts revision and row admission`() =
        runTest {
            val reader = mockk<TaskChecklistRepository>()
            coEvery { reader.page(actor, any()) } answers { page(secondArg()) }
            val store = store()
            val window = TaskEditorChecklistWindow(reader, store, backgroundScope)
            window.bind(actor, store.generation.current())
            runCurrent()
            assertTrue(window.admits(1))
            coEvery { reader.page(actor, any()) } returns Outcome.Failure(AppError.Access("Denied"))
            window.refresh()
            runCurrent()
            assertTrue(window.state.items.isEmpty())
            assertEquals(null, window.state.totalCount)
            assertEquals(null, window.state.collectionVersion)
            assertFalse(window.admits(1))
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

    private fun page(query: TaskChecklistPageQuery): Outcome<TaskChecklistPage> {
        val all = (1..1000).map { TaskStep(it, 41, "Step $it", it % 2 == 0, it - 700) }
        val values =
            when {
                query.beforeStepId != null -> all.filter { it.id < requireNotNull(query.beforeStepId) }.takeLast(50)
                query.cursor != null -> all.drop(query.cursor!!.toInt()).take(50)
                query.anchorStepId != null -> all.drop(requireNotNull(query.anchorStepId) - 1).take(50)
                else -> all.take(50)
            }
        val next =
            values
                .lastOrNull()
                ?.id
                ?.takeIf { it < 1000 }
                ?.toString()
        val total = 1000.takeIf { query.cursor == null }
        val completed = 500.takeIf { query.cursor == null }
        return Outcome.Success(TaskChecklistPage(CollectionPage(values, next, "revision", total), completed, query.anchorStepId != null))
    }
}
