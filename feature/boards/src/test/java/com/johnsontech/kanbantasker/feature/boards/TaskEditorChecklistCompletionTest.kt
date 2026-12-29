package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskChecklistPage
import com.johnsontech.kanbantasker.core.model.TaskStep
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TaskEditorChecklistCompletionTest {
    private val owner = CollectionOwner("Development", 17, 1, 1)
    private val step = TaskStep(11, 41, "Original", false, 0)
    private val repository = mockk<TaskChecklistRepository>()
    private val signals = mockk<TaskMutationSignals>()
    private val store = TaskEditorStateStore()

    @Test
    fun `pending completion is immediate and refresh cannot overwrite it before receipt`() =
        runTest {
            val controller = controller()
            val receipt = CompletableDeferred<Outcome<TaskStep>>()
            val refresh = CompletableDeferred<Outcome<TaskChecklistPage>>()
            coEvery { repository.setCompletion(owner, any()) } coAnswers { receipt.await() }
            coEvery { repository.page(owner, any()) } coAnswers { refresh.await() }
            val action = toggle()
            controller.handle(action)
            assertTrue(
                store.value.checklistCatalog.items
                    .single()
                    .isComplete,
            )
            assertEquals(1, store.value.checklistCatalog.completedCount)
            controller.handle(action)
            controller.handle(TaskEditorAction.RefreshChecklist)
            runCurrent()
            coVerify(exactly = 1) { repository.page(owner, any()) }
            coVerify(exactly = 1) { repository.setCompletion(owner, match { it.isComplete && it.stepId == step.id }) }
            val saved = step.copy(title = "Renamed elsewhere", isComplete = true)
            receipt.complete(Outcome.Success(saved))
            runCurrent()
            assertEquals(
                saved,
                store.value.checklistCatalog.items
                    .single(),
            )
            assertEquals(1, store.value.checklistCatalog.completedCount)
            assertTrue(store.value.checklistCatalog.loading)
            assertEquals("Unrelated task draft", store.value.title)
            refresh.complete(page(saved))
            runCurrent()
            assertEquals(1, store.value.checklistCatalog.completedCount)
            assertFalse(store.value.childWriteUncertain)
            coVerify(exactly = 1) { signals.publish(any()) }
        }

    @Test
    fun `completion refresh preserves the visible anchor instead of starting at the toggled row`() =
        runTest {
            val earlier = step.copy(id = 10, title = "Earlier visible step", position = 0)
            val controller = controller(listOf(earlier, step))
            val window = store.value.checklistCatalog
            controller.handle(TaskEditorAction.ChecklistViewport(EditorCatalogViewport(earlier.id, 7, window.identity, window.publication)))
            val saved = step.copy(isComplete = true)
            coEvery { repository.setCompletion(owner, any()) } returns Outcome.Success(saved)
            coEvery { repository.page(owner, any()) } returns
                Outcome.Success(TaskChecklistPage(CollectionPage(listOf(earlier, saved), null, "next", 2), 1, false))
            controller.handle(toggle())
            runCurrent()
            coVerify(exactly = 1) { repository.page(owner, match { it.anchorStepId == earlier.id }) }
            assertEquals(listOf(earlier, saved), store.value.checklistCatalog.items)
            assertEquals(
                7,
                store.value.checklistCatalog.viewport
                    ?.offset,
            )
        }

    @Test
    fun `uncertain save restores row and prevents automatic or manual duplicate write`() =
        runTest {
            val controller = controller()
            val receipt = CompletableDeferred<Outcome<TaskStep>>()
            coEvery { repository.setCompletion(owner, any()) } coAnswers { receipt.await() }
            controller.handle(toggle())
            assertTrue(
                store.value.checklistCatalog.items
                    .single()
                    .isComplete,
            )
            runCurrent()
            receipt.complete(Outcome.Failure(AppError.Network("Lost acknowledgement")))
            runCurrent()
            assertEquals(
                step,
                store.value.checklistCatalog.items
                    .single(),
            )
            assertEquals(0, store.value.checklistCatalog.completedCount)
            assertTrue(store.value.childWriteUncertain)
            assertFalse(store.value.auxiliaryBusy)
            controller.handle(toggle())
            runCurrent()
            coVerify(exactly = 1) { repository.setCompletion(owner, any()) }
            coVerify(exactly = 1) { repository.page(owner, any()) }
        }

    @Test
    fun `late completion cannot overwrite replacement owner or publish into its session`() =
        runTest {
            val controller = controller()
            val receipt = CompletableDeferred<Outcome<TaskStep>>()
            coEvery { repository.setCompletion(owner, any()) } coAnswers { withContext(NonCancellable) { receipt.await() } }
            controller.handle(toggle())
            runCurrent()
            val next = owner.copy(accountId = 99, sessionGeneration = 2)
            val replacement = step.copy(title = "Other account")
            coEvery { repository.page(next, any()) } returns page(replacement)
            val token = store.generation.advance()
            store.update { copy(catalogs = catalogs.copy(owner = next), auxiliaryBusy = false, childWriteUncertain = false) }
            controller.bind(next, token)
            runCurrent()
            receipt.complete(Outcome.Success(step.copy(isComplete = true)))
            runCurrent()
            assertEquals(
                replacement,
                store.value.checklistCatalog.items
                    .single(),
            )
            coVerify(exactly = 0) { signals.publish(any()) }
        }

    private fun TestScope.controller(steps: List<TaskStep> = listOf(step)): TaskEditorChecklistController {
        coEvery { repository.page(owner, any()) } returns
            Outcome.Success(TaskChecklistPage(CollectionPage(steps, null, "revision", steps.size), 0, false))
        coEvery { signals.publish(any()) } returns Unit
        store.replace(
            TaskEditorUiState(
                workspaceId = 9,
                boardId = 3,
                taskId = 41,
                task = KanbanTask(41, 3, "Task", category = "Backlog"),
                title = "Unrelated task draft",
                catalogs = TaskEditorCatalogState(owner = owner),
            ),
        )
        return TaskEditorChecklistController(repository, signals, store, backgroundScope).also {
            it.bind(owner, store.generation.current())
            runCurrent()
        }
    }

    private fun toggle() =
        TaskEditorAction.ToggleStep(step, store.value.checklistCatalog.identity, store.value.checklistCatalog.publication)

    private fun page(item: TaskStep) =
        Outcome.Success(TaskChecklistPage(CollectionPage(listOf(item), null, "revision", 1), if (item.isComplete) 1 else 0, false))
}
