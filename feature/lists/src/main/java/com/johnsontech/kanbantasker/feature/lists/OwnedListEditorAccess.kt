package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft

internal data class OwnedListEditorAccess(
    val repositories: ListEditorRepositories,
    val currentOwner: () -> CollectionOwner?,
    val refresh: () -> Unit,
)

internal suspend fun ListsEditorEnvironment.saveList(
    editor: ListEditorState,
    draft: TaskListDraft,
) = owned?.let { access ->
    val owner = editor.owner ?: return@let missingEditorOwner()
    access.repositories.writes.saveList(owner, editor.workspaceId, draft)
} ?: repository.saveList(editor.workspaceId, draft)

internal suspend fun ListsEditorEnvironment.saveItem(
    editor: ListItemEditorState,
    draft: TaskListItemDraft,
) = owned?.let { access ->
    val owner = editor.owner ?: return@let missingEditorOwner()
    access.repositories.writes.saveItem(owner, editor.workspaceId, draft)
} ?: repository.saveItem(editor.workspaceId, draft)

private fun missingEditorOwner() = Outcome.Failure(AppError.Authentication("Reopen this editor after sign-in completes."))
