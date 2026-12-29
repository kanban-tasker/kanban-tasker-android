package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Reauthorizes exact editable records; a catalog summary never becomes an update payload. */
internal class OwnedListEditors(
    private val environment: ListsEditorEnvironment,
) {
    private val access = requireNotNull(environment.owned)
    private var generation = 0L
    private var job: Job? = null

    init {
        environment.scope.launch {
            access.repositories.reads.collectionOwner
                .collect { invalidate() }
        }
    }

    fun list(action: ListEditorAction) {
        if (submitting() || !acceptOwner(action.originalOwner)) return
        if (action is ListEditorAction.OpenEdit) {
            read(
                request = { owner, workspace -> access.repositories.reads.metadata(owner, workspace, action.list.id) },
                accepted = { record ->
                    if (record.editableIn(action.list.id, environment.state.value.workspaceId)) {
                        handleListEditorAction(ListEditorAction.OpenEdit(record), environment.state.value.workspaceId, environment)
                    } else {
                        fail(AppError.NotFound())
                    }
                },
            )
            return
        }
        if (action == ListEditorAction.OpenCreate || action == ListEditorAction.Dismiss) invalidate()
        if (environment.state.value.editorLoading) return
        handleListEditorAction(action, environment.state.value.workspaceId, environment)
    }

    fun item(action: ListItemEditorAction) {
        if (submitting() || !acceptOwner(action.originalOwner)) return
        if (action is ListItemEditorAction.OpenEdit) {
            read(
                request = { owner, workspace -> access.repositories.reads.item(owner, workspace, action.item.listId, action.item.id) },
                accepted = { record ->
                    if (record.editableIn(action.item.id, action.item.listId)) {
                        handleListItemEditorAction(ListItemEditorAction.OpenEdit(record), environment.state.value.workspaceId, environment)
                    } else {
                        fail(AppError.NotFound())
                    }
                },
            )
            return
        }
        if (action is ListItemEditorAction.OpenCreate || action == ListItemEditorAction.Dismiss) invalidate()
        if (environment.state.value.editorLoading) return
        handleListItemEditorAction(action, environment.state.value.workspaceId, environment)
    }

    fun invalidate() {
        generation++
        job?.cancel()
        environment.state.update { it.copy(editorLoading = false) }
    }

    private fun <T> read(
        request: suspend (CollectionOwner, Int) -> Outcome<T>,
        accepted: (T) -> Unit,
    ) {
        if (submitting()) return
        val owner = access.currentOwner() ?: return
        val workspace = environment.state.value.workspaceId ?: return
        invalidate()
        val token = generation
        environment.state.update { it.copy(editorLoading = true, error = null) }
        job =
            environment.scope.launch {
                val result = request(owner, workspace)
                if (!owns(owner, workspace, token)) return@launch
                environment.state.update { it.copy(editorLoading = false) }
                when (result) {
                    is Outcome.Success -> accepted(result.value)
                    is Outcome.Failure -> fail(result.error)
                }
            }
    }

    private suspend fun owns(
        owner: CollectionOwner,
        workspace: Int,
        token: Long,
    ): Boolean {
        val transportOwner =
            access.repositories.reads.collectionOwner
                .first()
        return token == generation &&
            environment.state.value.workspaceId == workspace &&
            access.currentOwner() == owner &&
            transportOwner == owner
    }

    private fun fail(error: AppError) {
        environment.state.update { it.copy(error = error, editorLoading = false) }
    }

    private fun acceptOwner(expected: CollectionOwner?): Boolean = expected == null || expected == access.currentOwner()

    private fun submitting(): Boolean =
        environment.state.value.listEditor
            ?.submitting == true ||
            environment.state.value.itemEditor
                ?.submitting == true
}

private fun TaskList.editableIn(
    expectedId: Int,
    workspaceId: Int?,
): Boolean = id == expectedId && this.workspaceId == workspaceId && archivedAt == null

private fun TaskListItem.editableIn(
    expectedId: Int,
    listId: Int,
): Boolean = id == expectedId && this.listId == listId && archivedAt == null
