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
import com.johnsontech.kanbantasker.core.model.TaskStepTitleCommand
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TaskEditorChecklistActionOwnershipTest {
    @Test
    fun `rename conflict keeps draft and requires explicit review before replacing the newer title`() =
        runTest {
            val owner = CollectionOwner("test", 17, 1, 1)
            val latest = TaskStep(11, 41, "Renamed elsewhere", true, 0)
            val repository = mockk<TaskChecklistRepository>()
            val signals = mockk<TaskMutationSignals>()
            coEvery { signals.publish(any()) } returns Unit
            coEvery { repository.page(owner, any()) } returns
                Outcome.Success(TaskChecklistPage(CollectionPage(listOf(latest), null, "revision", 1), 1, false))
            coEvery { repository.rename(owner, any()) } returns
                Outcome.Failure(AppError.Conflict("Title changed", "step_title_changed"))
            coEvery { repository.step(owner, any()) } returns Outcome.Success(latest)
            val store = TaskEditorStateStore()
            store.replace(
                TaskEditorUiState(
                    workspaceId = 9,
                    boardId = 3,
                    taskId = 41,
                    task = KanbanTask(41, 3, "Task", category = "To Do"),
                    catalogs = TaskEditorCatalogState(owner = owner),
                    editingStepId = 11,
                    editingStepTitle = "My draft",
                    editingStepOriginalTitle = "Old title",
                ),
            )
            val controller = TaskEditorChecklistController(repository, signals, store, backgroundScope)
            controller.bind(owner, store.generation.current())
            runCurrent()
            controller.handle(TaskEditorAction.SaveStepEdit)
            runCurrent()
            assertEquals("My draft", store.value.editingStepTitle)
            assertEquals("Old title", store.value.editingStepOriginalTitle)
            assertFalse(store.value.childWriteUncertain)
            coVerify(exactly = 0) { repository.step(any(), any()) }
            controller.handle(TaskEditorAction.ReviewStepEdit)
            runCurrent()
            assertEquals("My draft", store.value.editingStepTitle)
            assertEquals(latest.title, store.value.editingStepOriginalTitle)
            assertEquals(null, store.value.failure)
            coVerify(exactly = 1) { repository.rename(any(), any()) }
            coEvery { repository.rename(owner, TaskStepTitleCommand(9, 41, 11, "My draft", latest.title)) } returns
                Outcome.Success(latest.copy(title = "My draft"))
            controller.handle(TaskEditorAction.SaveStepEdit)
            runCurrent()
            assertEquals(null, store.value.editingStepId)
            coVerify { repository.rename(owner, TaskStepTitleCommand(9, 41, 11, "My draft", latest.title)) }
        }

    @Test
    fun `an evicted checklist edit retains original title and persists uncertainty until ACK`() =
        runTest {
            val owner = CollectionOwner("first", 17, 1, 1)
            val step = TaskStep(11, 41, "Old title", true, -700)
            val reads = mockk<TaskChecklistRepository>()
            val signals = mockk<TaskMutationSignals>()
            val pending = CompletableDeferred<Outcome<TaskStep>>()
            coEvery { signals.publish(any()) } returns Unit
            coEvery { reads.page(any(), any()) } returns
                Outcome.Success(TaskChecklistPage(CollectionPage(emptyList(), null, "revision", 1), 1, false))
            coEvery { reads.rename(owner, TaskStepTitleCommand(9, 41, 11, "Changed title", "Old title")) } coAnswers { pending.await() }
            val store = TaskEditorStateStore()
            store.replace(
                TaskEditorUiState(
                    workspaceId = 9,
                    boardId = 3,
                    taskId = 41,
                    task = KanbanTask(41, 3, "Task", category = "To Do"),
                    catalogs = TaskEditorCatalogState(owner = owner),
                    editingStepId = 11,
                    editingStepTitle = "Changed title",
                    editingStepOriginalTitle = "Old title",
                ),
            )
            val controller = TaskEditorChecklistController(reads, signals, store, backgroundScope)
            controller.bind(owner, store.generation.current())
            runCurrent()
            controller.handle(TaskEditorAction.SaveStepEdit)
            runCurrent()
            assertTrue(store.value.childWriteUncertain)
            coVerify(exactly = 1) { reads.rename(owner, TaskStepTitleCommand(9, 41, 11, "Changed title", "Old title")) }
            coVerify(exactly = 0) { reads.step(any(), any()) }
            pending.complete(Outcome.Success(step.copy(title = "Changed title")))
            runCurrent()
            assertFalse(store.value.childWriteUncertain)
            coVerify { reads.page(owner, match { it.anchorStepId == 11 }) }
        }

    @Test
    fun `held row callback cannot mutate an identical row in a replacement owner environment`() =
        runTest {
            val original = CollectionOwner("first", 17, 1, 1)
            val replacement = original.copy(environment = "second")
            val step = TaskStep(11, 41, "Same row", false, 0)
            val reads = mockk<TaskChecklistRepository>()
            val signals = mockk<TaskMutationSignals>()
            coEvery { signals.publish(any()) } returns Unit
            coEvery { reads.page(any(), any()) } returns
                Outcome.Success(TaskChecklistPage(CollectionPage(listOf(step), null, "revision", 1), 0, false))
            coEvery { reads.setCompletion(any(), any()) } returns Outcome.Success(step.copy(isComplete = true))
            val store = TaskEditorStateStore()
            store.replace(
                TaskEditorUiState(
                    workspaceId = 9,
                    boardId = 3,
                    taskId = 41,
                    task = KanbanTask(41, 3, "Task", category = "To Do"),
                    catalogs = TaskEditorCatalogState(owner = original),
                ),
            )
            val controller = TaskEditorChecklistController(reads, signals, store, backgroundScope)
            controller.bind(original, store.generation.current())
            runCurrent()
            val held =
                TaskEditorAction.ToggleStep(
                    step,
                    store.state.value.checklistCatalog.identity,
                    store.state.value.checklistCatalog.publication,
                )
            val token = store.generation.advance()
            store.update { copy(catalogs = catalogs.copy(owner = replacement)) }
            controller.bind(replacement, token)
            runCurrent()
            controller.handle(held)
            runCurrent()
            coVerify(exactly = 0) { reads.setCompletion(any(), any()) }
        }
}
