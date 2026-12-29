package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationKind
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignal
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskStepAppendCommand
import com.johnsontech.kanbantasker.core.model.TaskStepPositionCommand
import com.johnsontech.kanbantasker.core.model.TaskStepReadQuery
import com.johnsontech.kanbantasker.core.model.TaskStepTitleCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class TaskEditorChecklistController(
    checklistRepository: TaskChecklistRepository,
    mutationSignals: TaskMutationSignals,
    private val store: TaskEditorStateStore,
    scope: CoroutineScope,
) {
    private val window = TaskEditorChecklistWindow(checklistRepository, store, scope)
    private val editor = TaskEditorChecklistEditor(checklistRepository, window, mutationSignals, store, scope)
    private val completion = TaskEditorChecklistCompletion(checklistRepository, window, mutationSignals, store, scope)
    private val order = TaskEditorChecklistOrderController(checklistRepository, window, mutationSignals, store, scope)

    fun bind(
        owner: CollectionOwner,
        token: Long,
    ) = window.bind(owner, token)

    fun clear() = window.bind(null)

    fun handle(action: TaskEditorAction.Checklist) {
        if (!admits(action)) return
        when (action) {
            is TaskEditorAction.ContinueChecklist -> window.more(action.preceding, action.identity)
            is TaskEditorAction.ChecklistViewport -> window.observe(action.viewport)
            TaskEditorAction.RefreshChecklist -> refresh()
            is TaskEditorAction.ToggleStep -> completion.toggle(action.step)
            TaskEditorAction.ShowChecklistOrder,
            TaskEditorAction.CancelChecklistOrder,
            is TaskEditorAction.MoveChecklistStep,
            TaskEditorAction.SaveChecklistOrder,
            -> order.handle(action)
            else -> editor.handle(action)
        }
    }

    private fun admits(action: TaskEditorAction.Checklist): Boolean {
        if (action !is TaskEditorAction.ChecklistRow) return true
        val current = store.value.checklistCatalog
        return action.identity == current.identity && action.publication == current.publication
    }

    private fun refresh() {
        if (!store.value.auxiliaryBusy) window.refresh()
    }
}

private class TaskEditorChecklistEditor(
    private val checklist: TaskChecklistRepository,
    private val window: TaskEditorChecklistWindow,
    private val mutationSignals: TaskMutationSignals,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
) {
    fun handle(action: TaskEditorAction.Checklist) {
        if (handleDraftChange(action)) return
        when (action) {
            is TaskEditorAction.BeginStepEdit -> beginEdit(action.step)
            TaskEditorAction.SaveStepEdit -> saveEdit()
            TaskEditorAction.ReviewStepEdit -> reviewEdit()
            is TaskEditorAction.DeleteStep -> delete(action.stepId)
            TaskEditorAction.AddStep -> add()
            else -> Unit
        }
    }

    private fun handleDraftChange(action: TaskEditorAction.Checklist): Boolean {
        when (action) {
            is TaskEditorAction.ChangeNewStepTitle -> store.update { copy(newStepTitle = action.value) }
            is TaskEditorAction.ChangeStepEditTitle -> store.update { copy(editingStepTitle = action.value) }
            TaskEditorAction.CancelStepEdit ->
                store.update { copy(editingStepId = null, editingStepTitle = "", editingStepOriginalTitle = null) }
            else -> return false
        }
        return true
    }

    private fun add() {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val existingTask = current.task ?: return
        val title = current.newStepTitle.trim()
        if (title.isEmpty() || current.auxiliaryBusy || current.catalogs.owner == null) return
        val owner = requireNotNull(current.catalogs.owner)
        val version = current.checklistCatalog.collectionVersion ?: return
        runMutation(
            operation = { checklist.append(owner, TaskStepAppendCommand(workspaceId, existingTask.id, title, version)) },
            onSuccess = { saved ->
                publishMutation(existingTask.id)
                copy(
                    newStepTitle = newStepTitle.takeUnless { it.trim() == title }.orEmpty(),
                    auxiliaryBusy = false,
                )
            },
            refreshAnchor = { it.step.id },
        )
    }

    private fun delete(stepId: Int) {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val existingTask = current.task ?: return
        if (current.auxiliaryBusy || current.catalogs.owner == null) return
        val owner = requireNotNull(current.catalogs.owner)
        if (!window.admits(stepId)) return
        runMutation(
            operation = { checklist.delete(owner, TaskStepReadQuery(workspaceId, existingTask.id, stepId)) },
            onSuccess = {
                publishMutation(existingTask.id)
                val updatedSteps = task?.steps.orEmpty().filterNot { it.id == stepId }
                copy(
                    task = task?.copy(steps = updatedSteps),
                    checklistOrder = checklistOrder.reconcile(updatedSteps),
                    editingStepId = editingStepId.takeUnless { it == stepId },
                    editingStepTitle = editingStepTitle.takeUnless { editingStepId == stepId }.orEmpty(),
                    editingStepOriginalTitle = editingStepOriginalTitle.takeUnless { editingStepId == stepId },
                    auxiliaryBusy = false,
                )
            },
        )
    }

    private fun beginEdit(step: TaskStep) {
        if (store.value.auxiliaryBusy) return
        if (!window.admits(step.id) ||
            store.value.checklistCatalog.items
                .none { it == step }
        ) {
            return
        }
        store.update { copy(editingStepId = step.id, editingStepTitle = step.title, editingStepOriginalTitle = step.title) }
    }

    private fun reviewEdit() {
        val current = store.value
        val owner = current.catalogs.owner ?: return
        val query = current.editingStepQuery() ?: return
        if (current.auxiliaryBusy || current.childWriteUncertain) return
        val token = store.generation.current()
        store.update { copy(auxiliaryBusy = true) }
        scope.launch {
            val result = checklist.step(owner, query)
            if (!store.generation.owns(token)) return@launch
            when (result) {
                is Outcome.Success ->
                    store.update {
                        copy(editingStepOriginalTitle = result.value.title, auxiliaryBusy = false, failure = null)
                    }
                is Outcome.Failure ->
                    store.update { copy(auxiliaryBusy = false, failure = result.error) }
            }
        }
    }

    private fun saveEdit() {
        val request = buildEditRequest() ?: return
        val owner = store.value.catalogs.owner ?: return
        runMutation(
            operation = { updateEditedStep(owner, request) },
            onSuccess = { saved ->
                publishMutation(request.taskId)
                copy(
                    task = task?.copy(steps = task.steps.map { if (it.id == saved.id) saved else it }),
                    editingStepId = null,
                    editingStepTitle = "",
                    editingStepOriginalTitle = null,
                    auxiliaryBusy = false,
                )
            },
            refreshAnchor = { it.id },
        )
    }

    private fun buildEditRequest(): StepEditRequest? {
        val current = store.value
        val workspaceId = current.workspaceId
        val existingTask = current.task
        val stepId = current.editingStepId
        if (workspaceId == null || existingTask == null || stepId == null) return null
        if (current.auxiliaryBusy) return null
        val title = current.editingStepTitle.trim()
        val expectedTitle = current.editingStepOriginalTitle ?: return null
        return StepEditRequest(workspaceId, existingTask.id, stepId, title, expectedTitle).takeIf { title.isNotEmpty() }
    }

    private suspend fun updateEditedStep(
        owner: CollectionOwner,
        request: StepEditRequest,
    ): Outcome<TaskStep> =
        checklist.rename(
            owner,
            TaskStepTitleCommand(request.workspaceId, request.taskId, request.stepId, request.title, request.expectedTitle),
        )

    private fun <T> runMutation(
        operation: suspend () -> Outcome<T>,
        onSuccess: TaskEditorUiState.(T) -> TaskEditorUiState,
        refreshAnchor: (T) -> Int? = { null },
    ) {
        if (store.value.childWriteUncertain) return
        val token = store.generation.current()
        store.update { copy(auxiliaryBusy = true, childWriteUncertain = true, failure = null, retryAction = null) }
        scope.launch {
            if (!store.generation.owns(token)) return@launch
            when (val result = operation()) {
                is Outcome.Success ->
                    if (store.generation.owns(token)) {
                        store.update { onSuccess(result.value).copy(childWriteUncertain = false, failure = null, retryAction = null) }
                        window.refresh(refreshAnchor(result.value))
                    }
                is Outcome.Failure ->
                    if (store.generation.owns(token)) {
                        store.update { acceptEditorChildFailure(result.error) }
                    }
            }
        }
    }

    private fun publishMutation(taskId: Int) {
        publishChecklistMutation(mutationSignals, store, scope, taskId)
    }
}

private data class StepEditRequest(
    val workspaceId: Int,
    val taskId: Int,
    val stepId: Int,
    val title: String,
    val expectedTitle: String,
)

private fun TaskEditorUiState.editingStepQuery(): TaskStepReadQuery? {
    val workspace = workspaceId ?: return null
    val task = taskId ?: return null
    val step = editingStepId ?: return null
    return TaskStepReadQuery(workspace, task, step)
}

private class TaskEditorChecklistOrderController(
    private val repository: TaskChecklistRepository,
    private val window: TaskEditorChecklistWindow,
    private val mutationSignals: TaskMutationSignals,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
) {
    fun handle(action: TaskEditorAction.Checklist) {
        when (action) {
            TaskEditorAction.ShowChecklistOrder -> show()
            TaskEditorAction.CancelChecklistOrder -> cancel()
            is TaskEditorAction.MoveChecklistStep -> move(action.stepId, action.offset)
            TaskEditorAction.SaveChecklistOrder -> cancel()
            else -> Unit
        }
    }

    private fun show() {
        val orderedIds =
            store.value.checklistCatalog.items
                .map(TaskStep::id)
        if (orderedIds.size < 2 || store.value.auxiliaryBusy) return
        store.update { copy(checklistOrder = ChecklistOrderUiState.open(orderedIds)) }
    }

    private fun cancel() {
        if (store.value.checklistOrder.saving) return
        store.update { copy(checklistOrder = ChecklistOrderUiState()) }
    }

    private fun move(
        stepId: Int,
        offset: Int,
    ) {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val existingTask = current.task ?: return
        val owner = current.catalogs.owner
        val version = current.checklistCatalog.collectionVersion ?: return
        val identity = current.checklistCatalog.identity
        if (!admitsChecklistMove(current, window, stepId, offset)) return
        val actor = requireNotNull(owner)
        val token = store.generation.current()
        store.update {
            copy(
                auxiliaryBusy = true,
                childWriteUncertain = true,
                checklistOrder = checklistOrder.copy(saving = true, failureMessage = null),
                failure = null,
                retryAction = null,
            )
        }
        scope.launch {
            if (!store.generation.owns(token) || !window.admits(stepId, identity)) return@launch
            when (val result = repository.position(actor, TaskStepPositionCommand(workspaceId, existingTask.id, stepId, offset, version))) {
                is Outcome.Success -> handleSuccess(token, existingTask.id, stepId)
                is Outcome.Failure -> handleFailure(token, result)
            }
        }
    }

    private fun handleSuccess(
        token: Long,
        taskId: Int,
        stepId: Int,
    ) {
        if (!store.generation.owns(token)) return
        publishChecklistMutation(mutationSignals, store, scope, taskId)
        store.update {
            copy(
                checklistOrder = checklistOrder.copy(saving = false, failureMessage = null),
                auxiliaryBusy = false,
                childWriteUncertain = false,
                operationMessage = "Checklist move saved.",
                failure = null,
                retryAction = null,
            )
        }
        window.refresh(stepId)
    }

    private fun handleFailure(
        token: Long,
        result: Outcome.Failure,
    ) {
        if (!store.generation.owns(token)) return
        store.update {
            copy(
                childWriteUncertain = acceptEditorChildFailure(result.error).childWriteUncertain,
                auxiliaryBusy = false,
                checklistOrder = checklistOrder.copy(saving = false, failureMessage = result.error.message),
                failure = result.error,
                retryAction = null,
            )
        }
    }
}

private fun admitsChecklistMove(
    state: TaskEditorUiState,
    window: TaskEditorChecklistWindow,
    stepId: Int,
    offset: Int,
): Boolean =
    state.catalogs.owner != null && !state.auxiliaryBusy && !state.childWriteUncertain && offset in listOf(-1, 1) && window.admits(stepId)

private fun ChecklistOrderUiState.reconcile(steps: List<TaskStep>): ChecklistOrderUiState {
    val currentIds = steps.sortedBy(TaskStep::position).map(TaskStep::id)
    if (!visible || !dirty) return copy(authoritativeIds = currentIds, draftIds = currentIds)
    return copy(
        authoritativeIds = currentIds,
        draftIds = draftIds.filter(currentIds::contains) + currentIds.filterNot(draftIds::contains),
    )
}

private fun publishChecklistMutation(
    mutationSignals: TaskMutationSignals,
    store: TaskEditorStateStore,
    scope: CoroutineScope,
    taskId: Int,
) {
    val current = store.value
    val workspaceId = current.workspaceId ?: return
    scope.launch {
        mutationSignals.publish(
            TaskMutationSignal(
                workspaceId = workspaceId,
                taskId = taskId,
                originBoardId = current.boardId,
                destinationBoardId = current.boardId,
                kind = TaskMutationKind.CHECKLIST_CHANGED,
            ),
        )
    }
}
