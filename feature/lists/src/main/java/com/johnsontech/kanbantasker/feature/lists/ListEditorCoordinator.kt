package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.RgbHexColor
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal fun handleListEditorAction(
    action: ListEditorAction,
    workspaceId: Int?,
    environment: ListsEditorEnvironment,
) {
    when (action) {
        ListEditorAction.OpenCreate ->
            workspaceId?.let {
                openCreateListEditor(
                    it,
                    environment.state,
                    environment.savedState,
                    environment.owned?.currentOwner?.invoke(),
                )
            }
        is ListEditorAction.OpenEdit ->
            workspaceId?.let {
                openEditListEditor(it, action.list, environment.state, environment.savedState, environment.owned?.currentOwner?.invoke())
            }
        is ListEditorAction.ChangeDraft ->
            changeListEditorDraft(action.draft, environment.state, environment.savedState)
        ListEditorAction.Save,
        ListEditorAction.Retry,
        -> saveListEditor(environment)
        ListEditorAction.Dismiss -> dismissListEditor(environment.state, environment.savedState)
    }
}

internal fun restoreListEditor(savedState: SavedStateHandle): ListEditorState? {
    if (savedState.get<Boolean>(LIST_EDITOR_OPEN_KEY) != true) return null
    val workspaceId = savedState.get<Int>(LIST_EDITOR_WORKSPACE_KEY) ?: return null
    return ListEditorState(
        workspaceId = workspaceId,
        uncertainCreate = savedState.get<Boolean>(LIST_EDITOR_UNCERTAIN_KEY) == true,
        draft =
            TaskListDraft(
                id = savedState.get<Int>(LIST_EDITOR_ID_KEY) ?: 0,
                name = savedState.get<String>(LIST_EDITOR_NAME_KEY).orEmpty(),
                notes = savedState[LIST_EDITOR_NOTES_KEY],
                colorHex = savedState.get<String>(LIST_EDITOR_COLOR_KEY) ?: DEFAULT_LIST_COLOR,
                iconKey = savedState.get<String>(LIST_EDITOR_ICON_KEY) ?: DEFAULT_LIST_ICON,
                sortOrder = savedState.get<Int>(LIST_EDITOR_SORT_ORDER_KEY) ?: 0,
            ),
    )
}

internal fun retainListEditorForWorkspace(
    editor: ListEditorState?,
    workspaceId: Int?,
    savedState: SavedStateHandle,
): ListEditorState? {
    if (editor?.workspaceId == workspaceId) return editor
    if (editor != null) persistListEditor(null, savedState)
    return null
}

private fun openCreateListEditor(
    workspaceId: Int,
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
    owner: CollectionOwner?,
) = updateListEditor(
    ListEditorState(workspaceId, TaskListDraft(name = ""), owner = owner),
    state,
    savedState,
)

private fun openEditListEditor(
    workspaceId: Int,
    list: TaskList,
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
    owner: CollectionOwner?,
) = updateListEditor(
    ListEditorState(
        workspaceId = workspaceId,
        draft = TaskListDraft(list.id, list.name, list.notes, list.colorHex, list.iconKey, list.sortOrder),
        owner = owner,
    ),
    state,
    savedState,
)

private fun changeListEditorDraft(
    draft: TaskListDraft,
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
) {
    val editor = state.value.listEditor ?: return
    if (editor.submitting || editor.uncertainCreate) return
    updateListEditor(editor.copy(draft = draft), state, savedState)
}

private fun dismissListEditor(
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
) {
    if (state.value.listEditor?.submitting == true) return
    updateListEditor(null, state, savedState)
}

private fun saveListEditor(environment: ListsEditorEnvironment) {
    val state = environment.state
    val savedState = environment.savedState
    val editor = state.value.listEditor ?: return
    if (editor.submitting || editor.uncertainCreate) return
    val normalizedColor = RgbHexColor.normalize(editor.draft.colorHex)
    val draft = editor.draft.copy(name = editor.draft.name.trim(), colorHex = normalizedColor ?: editor.draft.colorHex)
    if (draft.name.isBlank()) {
        updateListEditor(editor.copy(failure = AppError.Validation("Enter a list name.")), state, savedState)
        return
    }
    if (normalizedColor == null) {
        updateListEditor(editor.copy(failure = AppError.Validation("Choose a valid list color.")), state, savedState)
        return
    }
    updateListEditor(editor.copy(draft = draft, submitting = true, failure = null, uncertainCreate = draft.id == 0), state, savedState)
    environment.scope.launch {
        val result = environment.saveList(editor, draft)
        completeListSubmission(editor, draft, result, environment)
    }
}

private fun completeListSubmission(
    editor: ListEditorState,
    draft: TaskListDraft,
    result: Outcome<TaskList>,
    environment: ListsEditorEnvironment,
) {
    val state = environment.state
    val savedState = environment.savedState
    val current = state.value.listEditor ?: return
    if (current.owner != editor.owner || !current.ownsSubmission(editor.workspaceId, draft)) return
    when (result) {
        is Outcome.Success -> {
            updateListEditor(null, state, savedState)
            environment.owned?.refresh?.invoke()
        }
        is Outcome.Failure ->
            updateListEditor(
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

private fun updateListEditor(
    editor: ListEditorState?,
    state: MutableStateFlow<ListsUiState>,
    savedState: SavedStateHandle,
) {
    state.update { it.copy(listEditor = editor) }
    persistListEditor(editor, savedState)
}

internal fun persistListEditor(
    editor: ListEditorState?,
    savedState: SavedStateHandle,
) {
    if (editor == null) {
        LIST_EDITOR_KEYS.forEach { savedState.remove<Any?>(it) }
        return
    }
    savedState[LIST_EDITOR_OPEN_KEY] = true
    savedState[LIST_EDITOR_WORKSPACE_KEY] = editor.workspaceId
    savedState[LIST_EDITOR_ID_KEY] = editor.draft.id
    savedState[LIST_EDITOR_NAME_KEY] = editor.draft.name
    savedState[LIST_EDITOR_NOTES_KEY] = editor.draft.notes
    savedState[LIST_EDITOR_COLOR_KEY] = editor.draft.colorHex
    savedState[LIST_EDITOR_ICON_KEY] = editor.draft.iconKey
    savedState[LIST_EDITOR_SORT_ORDER_KEY] = editor.draft.sortOrder
    savedState[LIST_EDITOR_UNCERTAIN_KEY] = editor.uncertainCreate
}

private fun ListEditorState.ownsSubmission(
    workspaceId: Int,
    submittedDraft: TaskListDraft,
): Boolean = this.workspaceId == workspaceId && draft == submittedDraft && submitting

private const val DEFAULT_LIST_COLOR = "#0C66E4"
private const val DEFAULT_LIST_ICON = "list.bullet"
private const val LIST_EDITOR_OPEN_KEY = "list_editor_open"
private const val LIST_EDITOR_WORKSPACE_KEY = "list_editor_workspace_id"
private const val LIST_EDITOR_ID_KEY = "list_editor_id"
private const val LIST_EDITOR_NAME_KEY = "list_editor_name"
private const val LIST_EDITOR_NOTES_KEY = "list_editor_notes"
private const val LIST_EDITOR_COLOR_KEY = "list_editor_color"
private const val LIST_EDITOR_ICON_KEY = "list_editor_icon"
private const val LIST_EDITOR_SORT_ORDER_KEY = "list_editor_sort_order"
private const val LIST_EDITOR_UNCERTAIN_KEY = "list_editor_uncertain_create"

private val LIST_EDITOR_KEYS =
    listOf(
        LIST_EDITOR_OPEN_KEY,
        LIST_EDITOR_WORKSPACE_KEY,
        LIST_EDITOR_ID_KEY,
        LIST_EDITOR_NAME_KEY,
        LIST_EDITOR_NOTES_KEY,
        LIST_EDITOR_COLOR_KEY,
        LIST_EDITOR_ICON_KEY,
        LIST_EDITOR_SORT_ORDER_KEY,
        LIST_EDITOR_UNCERTAIN_KEY,
    )
