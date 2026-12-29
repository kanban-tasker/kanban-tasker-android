package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import java.time.Instant

internal fun restoreItemEditor(savedState: SavedStateHandle): ListItemEditorState? {
    if (savedState.get<Boolean>(ITEM_EDITOR_OPEN_KEY) != true) return null
    val workspaceId = savedState.get<Int>(ITEM_EDITOR_WORKSPACE_KEY) ?: return null
    val listId = savedState.get<Int>(ITEM_EDITOR_LIST_ID_KEY) ?: return null
    return ListItemEditorState(
        workspaceId = workspaceId,
        uncertainCreate = savedState.get<Boolean>(ITEM_EDITOR_UNCERTAIN_KEY) == true,
        draft =
            TaskListItemDraft(
                id = savedState.int(ITEM_EDITOR_ID_KEY, 0),
                listId = listId,
                title = savedState.string(ITEM_EDITOR_TITLE_KEY, ""),
                notes = savedState[ITEM_EDITOR_NOTES_KEY],
                tags = savedState[ITEM_EDITOR_TAGS_KEY],
                isCompleted = savedState.boolean(ITEM_EDITOR_COMPLETED_KEY, false),
                sortOrder = savedState.int(ITEM_EDITOR_SORT_ORDER_KEY, 0),
                dueAt = savedState.dueAt(),
                recurrenceKind = savedState.string(ITEM_EDITOR_RECURRENCE_KEY, "None"),
                recurrenceInterval = savedState.int(ITEM_EDITOR_INTERVAL_KEY, 1),
            ),
    )
}

internal fun persistItemEditor(
    editor: ListItemEditorState?,
    savedState: SavedStateHandle,
) {
    if (editor == null) {
        ITEM_EDITOR_KEYS.forEach { savedState.remove<Any?>(it) }
        return
    }
    savedState[ITEM_EDITOR_OPEN_KEY] = true
    savedState[ITEM_EDITOR_WORKSPACE_KEY] = editor.workspaceId
    savedState[ITEM_EDITOR_ID_KEY] = editor.draft.id
    savedState[ITEM_EDITOR_LIST_ID_KEY] = editor.draft.listId
    savedState[ITEM_EDITOR_TITLE_KEY] = editor.draft.title
    savedState[ITEM_EDITOR_NOTES_KEY] = editor.draft.notes
    savedState[ITEM_EDITOR_TAGS_KEY] = editor.draft.tags
    savedState[ITEM_EDITOR_COMPLETED_KEY] = editor.draft.isCompleted
    savedState[ITEM_EDITOR_SORT_ORDER_KEY] = editor.draft.sortOrder
    savedState[ITEM_EDITOR_DUE_AT_KEY] =
        editor.draft.dueAt
            ?.value
            ?.toEpochMilli()
    savedState[ITEM_EDITOR_RECURRENCE_KEY] = editor.draft.recurrenceKind
    savedState[ITEM_EDITOR_INTERVAL_KEY] = editor.draft.recurrenceInterval
    savedState[ITEM_EDITOR_UNCERTAIN_KEY] = editor.uncertainCreate
}

private fun SavedStateHandle.int(
    key: String,
    fallback: Int,
): Int = get<Int>(key) ?: fallback

private fun SavedStateHandle.string(
    key: String,
    fallback: String,
): String = get<String>(key) ?: fallback

private fun SavedStateHandle.boolean(
    key: String,
    fallback: Boolean,
): Boolean = get<Boolean>(key) ?: fallback

private fun SavedStateHandle.dueAt(): InstantValue? = get<Long>(ITEM_EDITOR_DUE_AT_KEY)?.let { InstantValue(Instant.ofEpochMilli(it)) }

private const val ITEM_EDITOR_OPEN_KEY = "list_item_editor_open"
private const val ITEM_EDITOR_WORKSPACE_KEY = "list_item_editor_workspace_id"
private const val ITEM_EDITOR_ID_KEY = "list_item_editor_id"
private const val ITEM_EDITOR_LIST_ID_KEY = "list_item_editor_list_id"
private const val ITEM_EDITOR_TITLE_KEY = "list_item_editor_title"
private const val ITEM_EDITOR_NOTES_KEY = "list_item_editor_notes"
private const val ITEM_EDITOR_TAGS_KEY = "list_item_editor_tags"
private const val ITEM_EDITOR_COMPLETED_KEY = "list_item_editor_completed"
private const val ITEM_EDITOR_SORT_ORDER_KEY = "list_item_editor_sort_order"
private const val ITEM_EDITOR_DUE_AT_KEY = "list_item_editor_due_at"
private const val ITEM_EDITOR_RECURRENCE_KEY = "list_item_editor_recurrence"
private const val ITEM_EDITOR_INTERVAL_KEY = "list_item_editor_interval"
private const val ITEM_EDITOR_UNCERTAIN_KEY = "list_item_editor_uncertain_create"

private val ITEM_EDITOR_KEYS =
    listOf(
        ITEM_EDITOR_OPEN_KEY,
        ITEM_EDITOR_WORKSPACE_KEY,
        ITEM_EDITOR_ID_KEY,
        ITEM_EDITOR_LIST_ID_KEY,
        ITEM_EDITOR_TITLE_KEY,
        ITEM_EDITOR_NOTES_KEY,
        ITEM_EDITOR_TAGS_KEY,
        ITEM_EDITOR_COMPLETED_KEY,
        ITEM_EDITOR_SORT_ORDER_KEY,
        ITEM_EDITOR_DUE_AT_KEY,
        ITEM_EDITOR_RECURRENCE_KEY,
        ITEM_EDITOR_INTERVAL_KEY,
        ITEM_EDITOR_UNCERTAIN_KEY,
    )
