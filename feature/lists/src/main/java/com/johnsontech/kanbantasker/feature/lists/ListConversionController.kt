package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskListItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

internal class ListConversionController(
    private val repository: ListsRepository,
    private val boardRepository: BoardRepository,
    private val scope: CoroutineScope,
    private val store: ListConversionStateStore,
) {
    private val generation = GenerationGuard()

    fun onWorkspaceChanged() {
        generation.advance()
    }

    fun onBoardsChanged() {
        val editor = store.editor ?: return
        val boardId = editor.selectedBoardId ?: return
        if (editor.workspaceId != store.uiState.workspaceId || store.uiState.boards.none { it.id == boardId }) {
            store.set(null)
            return
        }
        if (editor.columns.isEmpty() && !editor.saving && !editor.loadingColumns) loadColumns(boardId)
    }

    fun onAction(action: ListConversionAction) {
        when (action) {
            is ListConversionAction.Open -> open(action.listId, action.item)
            is ListConversionAction.SelectBoard -> selectBoard(action.boardId)
            is ListConversionAction.SelectColumn -> selectColumn(action.columnName)
            ListConversionAction.Submit -> submit()
            ListConversionAction.Retry -> retry()
            ListConversionAction.Dismiss -> dismiss()
            ListConversionAction.ShowBoards, ListConversionAction.ShowColumns, ListConversionAction.HidePicker,
            is ListConversionAction.SelectColumnId,
            -> Unit
        }
    }

    private fun open(
        listId: Int,
        item: TaskListItem,
    ) {
        val state = store.uiState
        val workspaceId = state.workspaceId ?: return
        val boardId = state.boards.firstOrNull()?.id
        store.set(
            ListConversionEditorState(
                workspaceId = workspaceId,
                listId = listId,
                itemId = item.id,
                itemTitle = item.title,
                selectedBoardId = boardId,
                loadingColumns = boardId != null,
            ),
        )
        boardId?.let(::loadColumns)
    }

    private fun selectBoard(boardId: Int) {
        val state = store.uiState
        if (state.boards.none { it.id == boardId }) return
        val editor = state.conversionEditor ?: return
        if (editor.selectedBoardId == boardId && editor.columns.isNotEmpty()) return
        store.set(
            editor.copy(
                selectedBoardId = boardId,
                selectedColumnName = null,
                columns = emptyList(),
                loadingColumns = true,
                failure = null,
            ),
        )
        loadColumns(boardId)
    }

    private fun selectColumn(columnName: String) {
        val editor = store.editor ?: return
        val canonical = editor.columns.firstOrNull { it.columnName.equals(columnName, true) }?.columnName ?: return
        store.set(editor.copy(selectedColumnName = canonical, failure = null))
    }

    private fun loadColumns(boardId: Int) {
        val editor = store.editor ?: return
        val token = generation.advance()
        scope.launch {
            val result = boardRepository.refreshBoard(editor.workspaceId, boardId)
            applyColumnsResult(token, editor, boardId, result)
        }
    }

    private fun applyColumnsResult(
        token: Long,
        editor: ListConversionEditorState,
        boardId: Int,
        result: Outcome<BoardSnapshot>,
    ) {
        if (!owns(token, editor, boardId)) return
        val current = store.editor ?: return
        when (result) {
            is Outcome.Success -> {
                val ordered = result.value.columns.sortedBy { it.position }
                val selected =
                    ordered.firstOrNull { it.columnName.equals(current.selectedColumnName, true) }?.columnName
                        ?: ordered.firstOrNull()?.columnName
                store.set(current.copy(columns = ordered, selectedColumnName = selected, loadingColumns = false, failure = null))
            }
            is Outcome.Failure ->
                store.set(
                    current.copy(
                        columns = emptyList(),
                        selectedColumnName = null,
                        loadingColumns = false,
                        failure = result.error,
                    ),
                )
        }
    }

    private fun submit() {
        val editor = store.editor ?: return
        val boardId = editor.selectedBoardId ?: return
        val columnName = editor.selectedColumnName?.takeIf { selected -> editor.columns.any { it.columnName == selected } } ?: return
        val token = generation.advance()
        store.set(editor.copy(saving = true, failure = null))
        scope.launch {
            val result = repository.convertToTask(editor.workspaceId, editor.listId, editor.itemId, boardId, columnName)
            applySubmitResult(token, editor, boardId, result)
        }
    }

    private fun applySubmitResult(
        token: Long,
        editor: ListConversionEditorState,
        boardId: Int,
        result: Outcome<KanbanTask>,
    ) {
        if (!owns(token, editor, boardId)) return
        when (result) {
            is Outcome.Success -> store.complete()
            is Outcome.Failure -> store.set(store.editor?.copy(saving = false, failure = result.error))
        }
    }

    private fun retry() {
        val editor = store.editor ?: return
        if (editor.canSubmit) submit() else editor.selectedBoardId?.let(::loadColumns)
    }

    private fun dismiss() {
        if (store.editor?.saving == true) return
        generation.advance()
        store.set(null)
    }

    private fun owns(
        token: Long,
        editor: ListConversionEditorState,
        boardId: Int,
    ): Boolean {
        val current = store.editor
        return generation.owns(token) &&
            current?.workspaceId == editor.workspaceId &&
            current.itemId == editor.itemId &&
            current.selectedBoardId == boardId
    }
}
