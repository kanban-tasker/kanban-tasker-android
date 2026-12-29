package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Restored/off-window destinations use an authorized point, never a complete board catalog. */
internal class TaskEditorLocationController(
    private val repository: TaskEditorRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
    private val onAuthorityDenied: (AppError) -> Unit,
    private val onReady: (CollectionOwner, Long) -> Unit,
) {
    private var owner: CollectionOwner? = null

    fun clear() {
        owner = null
    }

    fun refresh(
        workspaceId: Int,
        context: TaskEditorContext,
        token: Long,
        expectedOwner: CollectionOwner,
    ) {
        owner = expectedOwner
        val selected = store.value.boardId ?: return
        if (selected == context.board.id) {
            publish(context.board, token)
        } else {
            load(workspaceId, selected, token)
        }
    }

    fun selectBoard(
        board: Board,
        expectedOwner: CollectionOwner,
        token: Long,
    ) {
        val current = store.value
        if (owner != expectedOwner || !store.generation.owns(token)) return
        if (current.locationBusy || board.workspaceId != current.workspaceId) return
        if (board.id == current.boardId) {
            store.update { copy(catalogs = catalogs.copy(loading = false, sheet = null, error = null)) }
            return
        }
        store.update {
            copy(
                boardId = board.id,
                category = "",
                recurrenceTargetColumn = null,
                columnOptions = emptyList(),
                catalogs = catalogs.copy(categoryProof = null, recurrenceProof = null),
            )
        }
        publish(board, token)
    }

    fun selectBoard(option: TaskBoardOption) {
        val current = store.value
        if (current.catalogs.selectedBoard?.id == option.id) return
        val workspace = current.workspaceId ?: return
        if (current.locationBusy || option.id <= 0) return
        store.update { copy(boardId = option.id, category = "", recurrenceTargetColumn = null, columnOptions = emptyList()) }
        load(workspace, option.id, store.generation.current())
    }

    fun retry() {
        val current = store.value
        if (current.locationBusy) return
        val workspace = current.workspaceId ?: return
        val board = current.boardId ?: return
        load(workspace, board, store.generation.current())
    }

    private fun load(
        workspace: Int,
        board: Int,
        token: Long,
    ) {
        val expected = owner ?: return
        store.update { copy(locationBusy = true, failure = null) }
        scope.launch {
            if (!store.generation.owns(token)) return@launch
            val result = repository.context(workspace, board, expected)
            if (!store.generation.owns(token) || expected != owner) return@launch
            when (result) {
                is Outcome.Success -> publish(result.value.board, token)
                is Outcome.Failure -> fail(result.error)
            }
        }
    }

    private fun publish(
        board: Board,
        token: Long,
    ) {
        if (!store.generation.owns(token) || board.id != store.value.boardId) return
        val expected = owner ?: return
        store.update {
            copy(
                boardOptions = listOf(TaskBoardOption(board.id, board.name)),
                catalogs = catalogs.copy(owner = expected, selectedBoard = board),
                locationBusy = false,
                failure = null,
                retryAction = null,
            )
        }
        onReady(expected, token)
    }

    private fun fail(error: AppError) {
        if (error is AppError.Access || error is AppError.Authentication || error is AppError.FeatureDenied) {
            onAuthorityDenied(error)
        } else {
            store.update { copy(locationBusy = false, failure = error, retryAction = TaskEditorAction.RetryLocation) }
        }
    }
}
