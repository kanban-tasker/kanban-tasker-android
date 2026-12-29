package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.RgbHexColor
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft

data class ListEditorState(
    val workspaceId: Int,
    val draft: TaskListDraft,
    val submitting: Boolean = false,
    val failure: AppError? = null,
    val uncertainCreate: Boolean = false,
    val owner: CollectionOwner? = null,
) {
    val canEdit: Boolean get() = !submitting && !uncertainCreate

    val canSave: Boolean
        get() = canEdit && draft.name.isNotBlank() && RgbHexColor.normalize(draft.colorHex) != null
}

data class ListItemEditorState(
    val workspaceId: Int,
    val draft: TaskListItemDraft,
    val submitting: Boolean = false,
    val failure: AppError? = null,
    val uncertainCreate: Boolean = false,
    val owner: CollectionOwner? = null,
) {
    val canEdit: Boolean get() = !submitting && !uncertainCreate

    val canSave: Boolean get() = canEdit && draft.title.isNotBlank()
}

sealed interface ListEditorAction {
    data object OpenCreate : ListEditorAction

    data class OpenEdit(
        val list: com.johnsontech.kanbantasker.core.model.TaskList,
        val expectedOwner: CollectionOwner? = null,
    ) : ListEditorAction

    data class ChangeDraft(
        val draft: TaskListDraft,
    ) : ListEditorAction

    data object Save : ListEditorAction

    data object Retry : ListEditorAction

    data object Dismiss : ListEditorAction
}

sealed interface ListItemEditorAction {
    data class OpenCreate(
        val listId: Int,
        val expectedOwner: CollectionOwner? = null,
    ) : ListItemEditorAction

    data class OpenEdit(
        val item: com.johnsontech.kanbantasker.core.model.TaskListItem,
        val expectedOwner: CollectionOwner? = null,
    ) : ListItemEditorAction

    data class ChangeDraft(
        val draft: TaskListItemDraft,
    ) : ListItemEditorAction

    data object Save : ListItemEditorAction

    data object Retry : ListItemEditorAction

    data object Dismiss : ListItemEditorAction
}

internal val ListEditorAction.originalOwner: CollectionOwner?
    get() = (this as? ListEditorAction.OpenEdit)?.expectedOwner

internal val ListItemEditorAction.originalOwner: CollectionOwner?
    get() =
        when (this) {
            is ListItemEditorAction.OpenCreate -> expectedOwner
            is ListItemEditorAction.OpenEdit -> expectedOwner
            else -> null
        }
