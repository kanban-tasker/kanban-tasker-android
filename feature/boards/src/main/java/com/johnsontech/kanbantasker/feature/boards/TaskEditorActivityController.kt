package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.TaskActivityRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskActivityCreateCommand
import com.johnsontech.kanbantasker.core.model.TaskActivityDeleteCommand
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskActivityUpdateCommand
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class TaskEditorActivityController(
    private val repository: TaskActivityRepository,
    private val sessionRepository: SessionRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
) {
    private val window = TaskEditorActivityWindow(repository, store, scope)

    fun bind(
        owner: CollectionOwner,
        token: Long,
    ) = window.bind(owner, token)

    fun clear() = window.bind(null)

    fun handle(action: TaskEditorAction.Activity) {
        if (!ownsActivityAction(action, store.value.activityCatalog)) return
        if (handleWindowAction(action)) return
        if (handleDraftChange(action)) return
        when (action) {
            is TaskEditorAction.BeginActivityEdit -> beginEdit(action.entry)
            is TaskEditorAction.DeleteActivity -> delete(action.activityId)
            TaskEditorAction.AddComment -> add()
            TaskEditorAction.SaveActivityEdit -> saveEdit()
            else -> Unit
        }
    }

    private fun handleDraftChange(action: TaskEditorAction.Activity): Boolean {
        when (action) {
            is TaskEditorAction.ChangeNewComment -> store.update { copy(newComment = action.value) }
            is TaskEditorAction.ChangeActivityEditBody -> store.update { copy(editingActivityBody = action.value) }
            TaskEditorAction.CancelActivityEdit -> store.update { copy(editingActivityId = null, editingActivityBody = "") }
            else -> return false
        }
        return true
    }

    private fun handleWindowAction(action: TaskEditorAction.Activity): Boolean {
        when (action) {
            is TaskEditorAction.ContinueActivity -> window.more(action.preceding, action.identity)
            is TaskEditorAction.ActivityViewport -> window.observe(action.viewport)
            TaskEditorAction.RefreshActivity -> window.refresh()
            else -> return false
        }
        return true
    }

    private fun add() {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val existingTask = current.task ?: return
        val body = current.newComment.trim()
        if (body.isEmpty() || current.auxiliaryBusy || current.catalogs.owner == null) return
        val owner = requireNotNull(current.catalogs.owner)
        runMutation(
            operation = { repository.add(owner, TaskActivityCreateCommand(workspaceId, existingTask.id, body)) },
            onSuccess = { entry ->
                copy(newComment = newComment.takeUnless { it.trim() == body }.orEmpty(), auxiliaryBusy = false)
            },
            refreshAnchor = { it.id },
        )
    }

    private fun beginEdit(entry: TaskActivityEntry) {
        if (entry.authorUserProfileId != currentUserId()) return
        if (!window.admits(entry.id) ||
            store.value.activityCatalog.items
                .none { it == entry }
        ) {
            return
        }
        store.update { copy(editingActivityId = entry.id, editingActivityBody = entry.body) }
    }

    private fun saveEdit() {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val existingTask = current.task ?: return
        val activityId = current.editingActivityId ?: return
        val body = current.editingActivityBody.trim()
        if (body.isEmpty() || current.auxiliaryBusy || current.catalogs.owner == null) return
        val owner = requireNotNull(current.catalogs.owner)
        runMutation(
            operation = { repository.update(owner, TaskActivityUpdateCommand(workspaceId, existingTask.id, activityId, body)) },
            onSuccess = { saved ->
                copy(
                    task =
                        task?.copy(
                            activityEntries = task.activityEntries.map { value -> if (value.id == saved.id) saved else value },
                        ),
                    editingActivityId = null,
                    editingActivityBody = "",
                    auxiliaryBusy = false,
                )
            },
            refreshAnchor = { it.id },
        )
    }

    private fun delete(activityId: Int) {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val existingTask = current.task ?: return
        if (current.auxiliaryBusy || !ownsActivity(activityId) || current.catalogs.owner == null) return
        val owner = requireNotNull(current.catalogs.owner)
        runMutation(
            operation = { repository.delete(owner, TaskActivityDeleteCommand(workspaceId, existingTask.id, activityId)) },
            onSuccess = {
                copy(
                    task = task?.copy(activityEntries = task.activityEntries.filterNot { it.id == activityId }),
                    editingActivityId = null,
                    editingActivityBody = "",
                    auxiliaryBusy = false,
                )
            },
        )
    }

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

    private fun ownsActivity(activityId: Int): Boolean =
        window.admits(activityId) &&
            store.value.activityCatalog.items
                .firstOrNull { it.id == activityId }
                ?.authorUserProfileId == currentUserId()

    private fun currentUserId(): Int? =
        when (val session = sessionRepository.state.value) {
            is SessionState.Authenticated -> session.user.id
            is SessionState.Locked -> session.user?.id
            else -> null
        }
}

private fun ownsActivityAction(
    action: TaskEditorAction.Activity,
    window: TaskEditorActivityWindowState,
): Boolean =
    when (action) {
        is TaskEditorAction.BeginActivityEdit -> action.identity == window.identity && action.publication == window.publication
        is TaskEditorAction.DeleteActivity -> action.identity == window.identity && action.publication == window.publication
        else -> true
    }
