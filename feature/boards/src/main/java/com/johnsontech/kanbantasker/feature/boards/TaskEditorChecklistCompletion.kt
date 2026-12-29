package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationKind
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignal
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskStepCompletionCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Immediate checkbox feedback; uncertain writes still require explicit reconciliation. */
internal class TaskEditorChecklistCompletion(
    private val repository: TaskChecklistRepository,
    private val window: TaskEditorChecklistWindow,
    private val mutations: TaskMutationSignals,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
) {
    fun toggle(step: TaskStep) {
        val current = store.value
        val owner = current.catalogs.owner ?: return
        val workspaceId = current.workspaceId ?: return
        val task = current.task ?: return
        if (!admits(step)) return
        val token = store.generation.current()
        val identity = window.state.identity
        val command = TaskStepCompletionCommand(workspaceId, task.id, step.id, !step.isComplete)
        store.update { copy(auxiliaryBusy = true, childWriteUncertain = true, failure = null, retryAction = null) }
        window.replaceStep(step.copy(isComplete = command.isComplete))
        scope.launch {
            if (!owns(owner, token, identity, task.id)) return@launch
            val result = repository.setCompletion(owner, command)
            if (!owns(owner, token, identity, task.id)) return@launch
            when (result) {
                is Outcome.Success -> {
                    accept(result.value)
                    mutations.publish(
                        TaskMutationSignal(workspaceId, task.id, task.boardId, task.boardId, TaskMutationKind.CHECKLIST_CHANGED),
                    )
                }
                is Outcome.Failure -> {
                    window.replaceStep(step)
                    store.update { acceptEditorChildFailure(result.error) }
                }
            }
        }
    }

    private fun admits(step: TaskStep): Boolean =
        !store.value.auxiliaryBusy && !store.value.childWriteUncertain && window.admits(step.id) && step in window.state.items

    private fun owns(
        owner: CollectionOwner,
        token: Long,
        identity: Long,
        taskId: Int,
    ): Boolean =
        store.generation.owns(token) &&
            store.value.catalogs.owner == owner &&
            store.value.taskId == taskId &&
            window.state.identity == identity

    private fun accept(saved: TaskStep) {
        window.replaceStep(saved)
        store.update {
            copy(
                task = task?.copy(steps = task.steps.map { if (it.id == saved.id) saved else it }),
                auxiliaryBusy = false,
                childWriteUncertain = false,
                failure = null,
                retryAction = null,
            )
        }
        window.refresh()
    }
}
