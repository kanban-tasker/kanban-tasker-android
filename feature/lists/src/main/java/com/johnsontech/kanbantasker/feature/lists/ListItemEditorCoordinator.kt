package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun handleListItemEditorAction(
    action: ListItemEditorAction,
    workspaceId: Int?,
    environment: ListsEditorEnvironment,
) {
    when (action) {
        is ListItemEditorAction.OpenCreate ->
            workspaceId?.let {
                openCreateItemEditor(
                    it,
                    action.listId,
                    environment.state,
                    environment.savedState,
                    environment.owned?.currentOwner?.invoke(),
                )
            }
        is ListItemEditorAction.OpenEdit ->
            workspaceId?.let {
                openEditItemEditor(it, action.item, environment.state, environment.savedState, environment.owned?.currentOwner?.invoke())
            }
        is ListItemEditorAction.ChangeDraft ->
            changeItemEditorDraft(action.draft, environment.state, environment.savedState)
        ListItemEditorAction.Save,
        ListItemEditorAction.Retry,
        -> saveItemEditor(environment)
        ListItemEditorAction.Dismiss -> dismissItemEditor(environment.state, environment.savedState)
    }
}

internal fun retainItemEditorForWorkspace(
    editor: ListItemEditorState?,
    workspaceId: Int?,
    savedState: SavedStateHandle,
): ListItemEditorState? {
    if (editor?.workspaceId == workspaceId) return editor
    if (editor != null) persistItemEditor(null, savedState)
    return null
}

private fun openCreateItemEditor(
    workspaceId: Int,
    listId: Int,
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
    owner: CollectionOwner?,
) = updateItemEditor(
    ListItemEditorState(workspaceId, TaskListItemDraft(listId = listId, title = ""), owner = owner),
    state,
    savedState,
)

private fun openEditItemEditor(
    workspaceId: Int,
    item: TaskListItem,
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
    owner: CollectionOwner?,
) = updateItemEditor(
    ListItemEditorState(workspaceId, item.toDraft(), owner = owner),
    state,
    savedState,
)

private fun changeItemEditorDraft(
    draft: TaskListItemDraft,
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
) {
    val editor = state.value.itemEditor ?: return
    if (editor.submitting || editor.uncertainCreate) return
    updateItemEditor(editor.copy(draft = draft), state, savedState)
}

private fun dismissItemEditor(
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
) {
    if (state.value.itemEditor?.submitting == true) return
    updateItemEditor(null, state, savedState)
}

private fun saveItemEditor(environment: ListsEditorEnvironment) {
    val state = environment.state
    val savedState = environment.savedState
    val editor = state.value.itemEditor ?: return
    if (editor.submitting || editor.uncertainCreate) return
    val draft = editor.draft.copy(title = editor.draft.title.trim())
    if (draft.title.isBlank()) {
        updateItemEditor(editor.copy(failure = AppError.Validation("Enter an item title.")), state, savedState)
        return
    }
    updateItemEditor(editor.copy(draft = draft, submitting = true, failure = null, uncertainCreate = draft.id == 0), state, savedState)
    environment.scope.launch {
        val result = environment.saveItem(editor, draft)
        completeItemSubmission(editor, draft, result, environment)
    }
}

private fun completeItemSubmission(
    editor: ListItemEditorState,
    draft: TaskListItemDraft,
    result: Outcome<TaskListItem>,
    environment: ListsEditorEnvironment,
) {
    val state = environment.state
    val savedState = environment.savedState
    val current = state.value.itemEditor ?: return
    if (current.owner != editor.owner || !current.ownsSubmission(editor.workspaceId, draft)) return
    when (result) {
        is Outcome.Success -> {
            updateItemEditor(null, state, savedState)
            environment.owned?.refresh?.invoke()
        }
        is Outcome.Failure ->
            updateItemEditor(
                current.copy(
                    submitting = false,
                    failure = result.error,
                    uncertainCreate =
                        draft.id == 0 && result.error.isUncertainListWrite(),
                ),
                state,
                savedState,
            )
    }
}

private fun updateItemEditor(
    editor: ListItemEditorState?,
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
) {
    state.update { it.copy(itemEditor = editor) }
    persistItemEditor(editor, savedState)
}

private fun TaskListItem.toDraft(): TaskListItemDraft =
    TaskListItemDraft(
        id = id,
        listId = listId,
        title = title,
        notes = notes,
        tags = tags,
        isCompleted = isCompleted,
        sortOrder = sortOrder,
        dueAt = dueAt,
        recurrenceKind = recurrenceKind,
        recurrenceInterval = recurrenceInterval,
    )

private fun ListItemEditorState.ownsSubmission(
    workspaceId: Int,
    submittedDraft: TaskListItemDraft,
): Boolean =
    this.workspaceId == workspaceId &&
        draft == submittedDraft &&
        submitting
