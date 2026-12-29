package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationKind
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignal
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.TaskChecklistPage
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.ui.InlineChecklistAction
import com.johnsontech.kanbantasker.core.ui.InlineChecklistKey
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InlineChecklistControllerTest {
    private val repository = mockk<TaskChecklistRepository>()
    private val owner = CollectionOwner("Development", 1, 1, 1)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val mutations = Signals()
    private val key = InlineChecklistKey(2, 3, 4)
    private val step = TaskStep(5, 4, "Original title", false, 0)

    @Test
    fun `toggle changes row and count immediately and receipt does not count twice`() =
        runTest {
            val controller = controller()
            attach(controller)
            val receipt = CompletableDeferred<Outcome<TaskStep>>()
            val refresh = CompletableDeferred<Outcome<TaskChecklistPage>>()
            coEvery { repository.setCompletion(owner, any()) } coAnswers { receipt.await() }
            coEvery { repository.page(owner, any()) } coAnswers { refresh.await() }
            val shown = controller.state.value.getValue(key)
            controller.dispatch(InlineChecklistAction.Toggle(key, step, shown.publication))
            assertTrue(
                controller.state.value
                    .getValue(key)
                    .steps
                    .single()
                    .isComplete,
            )
            assertEquals(
                1,
                controller.state.value
                    .getValue(key)
                    .completed,
            )
            assertTrue(
                controller.state.value
                    .getValue(key)
                    .saving,
            )
            controller.dispatch(InlineChecklistAction.Refresh(key))
            runCurrent()
            coVerify(exactly = 1) { repository.page(owner, any()) }
            val renamed = step.copy(title = "Renamed elsewhere", isComplete = true)
            receipt.complete(Outcome.Success(renamed))
            runCurrent()
            val revalidating = controller.state.value.getValue(key)
            assertTrue(revalidating.loading)
            assertEquals(renamed, revalidating.steps.single())
            assertEquals(1, revalidating.completed)
            refresh.complete(page(listOf(renamed)))
            runCurrent()
            assertEquals(
                1,
                controller.state.value
                    .getValue(key)
                    .completed,
            )
            coVerify(exactly = 1) { repository.setCompletion(owner, any()) }
        }

    @Test
    fun `uncertain save rolls back optimistic row and count without replaying the write`() =
        runTest {
            val controller = controller()
            attach(controller)
            val receipt = CompletableDeferred<Outcome<TaskStep>>()
            coEvery { repository.setCompletion(owner, any()) } coAnswers { receipt.await() }
            controller.dispatch(
                InlineChecklistAction.Toggle(
                    key,
                    step,
                    controller.state.value
                        .getValue(key)
                        .publication,
                ),
            )
            assertTrue(
                controller.state.value
                    .getValue(key)
                    .steps
                    .single()
                    .isComplete,
            )
            runCurrent()
            receipt.complete(Outcome.Failure(AppError.Network("Lost response")))
            runCurrent()
            val failed = controller.state.value.getValue(key)
            assertEquals(step, failed.steps.single())
            assertEquals(0, failed.completed)
            assertFalse(failed.canToggle)
            assertNotNull(failed.error)
            controller.dispatch(InlineChecklistAction.Toggle(key, step, failed.publication))
            runCurrent()
            coVerify(exactly = 1) { repository.setCompletion(owner, any()) }
            coVerify(exactly = 1) { repository.page(owner, any()) }
        }

    @Test
    fun `transient refresh failure retains rows but access denial clears them`() =
        runTest {
            val controller = controller()
            attach(controller)
            coEvery { repository.page(owner, any()) } returns Outcome.Failure(AppError.Network("Offline"))
            controller.dispatch(InlineChecklistAction.Refresh(key))
            runCurrent()
            assertEquals(
                listOf(step),
                controller.state.value
                    .getValue(key)
                    .steps,
            )
            assertFalse(
                controller.state.value
                    .getValue(key)
                    .canToggle,
            )
            coEvery { repository.page(owner, any()) } returns Outcome.Failure(AppError.Access("Access removed"))
            controller.dispatch(InlineChecklistAction.Refresh(key))
            runCurrent()
            assertTrue(
                controller.state.value
                    .getValue(key)
                    .steps
                    .isEmpty(),
            )
        }

    @Test
    fun `duplicate visible cards share a page and recent return retains its height`() =
        runTest {
            val controller = controller()
            val first = Any()
            val second = Any()
            controller.dispatch(InlineChecklistAction.Attach(key, first))
            controller.dispatch(InlineChecklistAction.Attach(key, second))
            runCurrent()
            coVerify(exactly = 1) { repository.page(owner, any()) }
            controller.dispatch(InlineChecklistAction.Detach(key, first))
            assertTrue(controller.state.value.containsKey(key))
            controller.dispatch(InlineChecklistAction.Detach(key, second))
            val retained = controller.state.value.getValue(key)
            controller.dispatch(InlineChecklistAction.Attach(key, first))
            assertEquals(retained, controller.state.value.getValue(key))
            runCurrent()
            coVerify(exactly = 1) { repository.page(owner, any()) }
        }

    @Test
    fun `recent previews are bounded and cleared on owner change`() =
        runTest {
            val controller = controller()
            repeat(40) { index ->
                val card = key.copy(taskId = index + 1)
                val lease = Any()
                controller.dispatch(InlineChecklistAction.Attach(card, lease))
                runCurrent()
                controller.dispatch(InlineChecklistAction.Detach(card, lease))
            }
            assertEquals(32, controller.state.value.size)
            assertTrue(key.copy(taskId = 1) !in controller.state.value)
            owners.value = null
            runCurrent()
            assertTrue(controller.state.value.isEmpty())
        }

    @Test
    fun `mutation invalidates an idle preview without a hidden read`() =
        runTest {
            val controller = controller()
            val lease = Any()
            controller.dispatch(InlineChecklistAction.Attach(key, lease))
            runCurrent()
            controller.dispatch(InlineChecklistAction.Detach(key, lease))
            mutations.publish(TaskMutationSignal(key.workspaceId, key.taskId, key.boardId, key.boardId, TaskMutationKind.CHECKLIST_CHANGED))
            runCurrent()
            assertTrue(controller.state.value.isEmpty())
            coVerify(exactly = 1) { repository.page(owner, any()) }
            controller.dispatch(InlineChecklistAction.Attach(key, lease))
            runCurrent()
            coVerify(exactly = 2) { repository.page(owner, any()) }
        }

    @Test
    fun `toggle sends completion only and preserves a concurrent server rename`() =
        runTest {
            val controller = controller()
            attach(controller)
            val saved = step.copy(title = "Renamed elsewhere", isComplete = true)
            coEvery { repository.setCompletion(owner, any()) } coAnswers {
                coEvery { repository.page(owner, any()) } returns page(listOf(saved))
                Outcome.Success(saved)
            }
            controller.dispatch(
                InlineChecklistAction.Toggle(
                    key,
                    step,
                    controller.state.value
                        .getValue(key)
                        .publication,
                ),
            )
            runCurrent()
            coVerify(exactly = 1) {
                repository.setCompletion(owner, match { it.stepId == step.id && it.isComplete && it.workspaceId == key.workspaceId })
            }
            assertEquals(
                saved,
                controller.state.value
                    .getValue(key)
                    .steps
                    .single(),
            )
            assertEquals(
                1,
                controller.state.value
                    .getValue(key)
                    .completed,
            )
        }

    @Test
    fun `double tap and stale rows cannot dispatch additional writes`() =
        runTest {
            val controller = controller()
            attach(controller)
            val result = CompletableDeferred<Outcome<TaskStep>>()
            coEvery { repository.setCompletion(owner, any()) } coAnswers { result.await() }
            controller.dispatch(
                InlineChecklistAction.Toggle(
                    key,
                    step.copy(title = "Stale"),
                    controller.state.value
                        .getValue(key)
                        .publication,
                ),
            )
            controller.dispatch(
                InlineChecklistAction.Toggle(
                    key,
                    step,
                    controller.state.value
                        .getValue(key)
                        .publication,
                ),
            )
            controller.dispatch(
                InlineChecklistAction.Toggle(
                    key,
                    step,
                    controller.state.value
                        .getValue(key)
                        .publication,
                ),
            )
            runCurrent()
            coVerify(exactly = 1) { repository.setCompletion(any(), any()) }
        }

    @Test
    fun `uncertain write requires a read before another toggle and never auto retries`() =
        runTest {
            val controller = controller()
            attach(controller)
            coEvery { repository.setCompletion(owner, any()) } returns Outcome.Failure(AppError.Network("Lost acknowledgement"))
            controller.dispatch(
                InlineChecklistAction.Toggle(
                    key,
                    step,
                    controller.state.value
                        .getValue(key)
                        .publication,
                ),
            )
            runCurrent()
            assertNotNull(
                controller.state.value
                    .getValue(key)
                    .error,
            )
            controller.dispatch(
                InlineChecklistAction.Toggle(
                    key,
                    step,
                    controller.state.value
                        .getValue(key)
                        .publication,
                ),
            )
            runCurrent()
            coVerify(exactly = 1) { repository.setCompletion(any(), any()) }
            coEvery { repository.page(owner, any()) } returns page(listOf(step.copy(isComplete = true)))
            controller.dispatch(InlineChecklistAction.Refresh(key))
            runCurrent()
            assertTrue(
                controller.state.value
                    .getValue(key)
                    .steps
                    .single()
                    .isComplete,
            )
            coVerify(exactly = 1) { repository.setCompletion(any(), any()) }
        }

    @Test
    fun `late read cannot restore private content after authority changes`() =
        runTest {
            val controller = controller()
            val pending = CompletableDeferred<Outcome<TaskChecklistPage>>()
            coEvery { repository.page(owner, any()) } coAnswers { withContext(NonCancellable) { pending.await() } }
            attach(controller)
            owners.value = null
            runCurrent()
            pending.complete(page())
            runCurrent()
            assertTrue(
                controller.state.value
                    .getValue(key)
                    .steps
                    .isEmpty(),
            )
            assertNotNull(
                controller.state.value
                    .getValue(key)
                    .error,
            )
        }

    @Test
    fun `late write after account change cannot notify the next account`() =
        runTest {
            val controller = controller()
            attach(controller)
            val pending = CompletableDeferred<Outcome<TaskStep>>()
            coEvery { repository.setCompletion(owner, any()) } coAnswers { withContext(NonCancellable) { pending.await() } }
            controller.dispatch(
                InlineChecklistAction.Toggle(
                    key,
                    step,
                    controller.state.value
                        .getValue(key)
                        .publication,
                ),
            )
            runCurrent()
            val next = owner.copy(accountId = 9, sessionGeneration = 2)
            coEvery { repository.page(next, any()) } returns page(emptyList())
            owners.value = next
            runCurrent()
            pending.complete(Outcome.Success(step.copy(isComplete = true)))
            runCurrent()
            assertTrue(
                controller.state.value
                    .getValue(key)
                    .steps
                    .isEmpty(),
            )
            assertTrue(mutations.published.isEmpty())
        }

    @Test
    fun `retired read cannot overwrite a reattached card`() =
        runTest {
            val controller = controller()
            val pending = CompletableDeferred<Outcome<TaskChecklistPage>>()
            coEvery { repository.page(owner, any()) } coAnswers { withContext(NonCancellable) { pending.await() } }
            val lease = Any()
            controller.dispatch(InlineChecklistAction.Attach(key, lease))
            runCurrent()
            controller.dispatch(InlineChecklistAction.Detach(key, lease))
            val fresh = step.copy(title = "Fresh")
            coEvery { repository.page(owner, any()) } returns page(listOf(fresh))
            attach(controller)
            pending.complete(page())
            runCurrent()
            assertEquals(
                fresh,
                controller.state.value
                    .getValue(key)
                    .steps
                    .single(),
            )
        }

    @Test
    fun `mutation during a read revalidates after the stale page returns`() =
        runTest {
            val controller = controller()
            val pending = CompletableDeferred<Outcome<TaskChecklistPage>>()
            coEvery { repository.page(owner, any()) } coAnswers { pending.await() }
            attach(controller)
            mutations.publish(TaskMutationSignal(2, 4, 3, 3, TaskMutationKind.CHECKLIST_CHANGED))
            runCurrent()
            val fresh = step.copy(isComplete = true)
            coEvery { repository.page(owner, any()) } returns page(listOf(fresh))
            pending.complete(page())
            runCurrent()
            assertEquals(
                fresh,
                controller.state.value
                    .getValue(key)
                    .steps
                    .single(),
            )
        }

    @Test
    fun `expansion is bounded and never drains long checklists`() =
        runTest {
            val controller = controller()
            coEvery { repository.page(owner, any()) } returns page(List(20) { step.copy(id = it + 1, position = it) }, 200)
            attach(controller)
            assertEquals(
                3,
                controller.state.value
                    .getValue(key)
                    .visibleSteps.size,
            )
            repeat(20) { controller.dispatch(InlineChecklistAction.Expand(key)) }
            assertEquals(
                20,
                controller.state.value
                    .getValue(key)
                    .visibleSteps.size,
            )
            assertFalse(
                controller.state.value
                    .getValue(key)
                    .canExpand,
            )
            coVerify(exactly = 1) { repository.page(owner, match { it.pageSize == 20 && it.cursor == null }) }
            controller.dispatch(InlineChecklistAction.Collapse(key))
            assertEquals(
                3,
                controller.state.value
                    .getValue(key)
                    .visibleSteps.size,
            )
        }

    @Test
    fun `old checkbox callback cannot mutate identical shared content under a new account`() =
        runTest {
            val controller = controller()
            attach(controller)
            val stale =
                InlineChecklistAction.Toggle(
                    key,
                    step,
                    controller.state.value
                        .getValue(key)
                        .publication,
                )
            owners.value = owner.copy(accountId = 9, sessionGeneration = 2)
            runCurrent()
            controller.dispatch(stale)
            runCurrent()
            coVerify(exactly = 0) { repository.setCompletion(any(), any()) }
            assertEquals(
                step,
                controller.state.value
                    .getValue(key)
                    .steps
                    .single(),
            )
        }

    private fun TestScope.controller(): InlineChecklistController {
        coEvery { repository.page(any(), any()) } returns page()
        return InlineChecklistController(repository, owners, mutations, backgroundScope).also { runCurrent() }
    }

    private fun TestScope.attach(controller: InlineChecklistController) {
        controller.dispatch(InlineChecklistAction.Attach(key, Any()))
        runCurrent()
    }

    private fun page(
        steps: List<TaskStep> = listOf(step),
        total: Int = steps.size,
    ): Outcome<TaskChecklistPage> =
        Outcome.Success(
            TaskChecklistPage(
                CollectionPage(steps, if (total > steps.size) "next" else null, "v1", total),
                steps.count { it.isComplete },
                false,
            ),
        )

    private class Signals : TaskMutationSignals {
        override val events = MutableSharedFlow<TaskMutationSignal>(extraBufferCapacity = 10)
        val published = mutableListOf<TaskMutationSignal>()

        override suspend fun publish(signal: TaskMutationSignal) {
            published.add(signal)
            events.emit(signal)
        }
    }
}
