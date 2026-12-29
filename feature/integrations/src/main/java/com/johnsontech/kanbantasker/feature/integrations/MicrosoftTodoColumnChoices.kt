package com.johnsontech.kanbantasker.feature.integrations

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import com.johnsontech.kanbantasker.core.ui.ColumnChoicePaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

sealed interface MicrosoftTodoColumnAction {
    data object Open : MicrosoftTodoColumnAction

    data object Close : MicrosoftTodoColumnAction

    data object More : MicrosoftTodoColumnAction

    data object Retry : MicrosoftTodoColumnAction

    data class Search(
        val query: String,
    ) : MicrosoftTodoColumnAction

    data class Select(
        val id: Int,
    ) : MicrosoftTodoColumnAction
}

internal class MicrosoftTodoColumnChoices(
    private val repository: ColumnCatalogRepository,
    private val scope: CoroutineScope,
    private val state: () -> MicrosoftTodoImportDestination,
    private val update: ((MicrosoftTodoImportDestination) -> MicrosoftTodoImportDestination) -> Unit,
) {
    private val paging = ColumnChoicePaging(repository, scope)
    private var generation = 0L
    private var owner: CollectionOwner? = null
    private var selectionJob: Job? = null

    init {
        update { it.copy(columnChoices = paging.state.value) }
        scope.launch { paging.state.collect { page -> update { it.copy(columnChoices = page) } } }
        scope.launch {
            repository.collectionOwner.collect { next ->
                if (owner != null && next != owner) {
                    close()
                    update { it.copy(columns = emptyList(), selectedColumnName = null, loadingColumns = false) }
                }
                owner = next
            }
        }
    }

    fun action(action: MicrosoftTodoColumnAction) {
        when (action) {
            MicrosoftTodoColumnAction.Open -> open()
            MicrosoftTodoColumnAction.Close -> close()
            MicrosoftTodoColumnAction.More -> paging.loadMore()
            MicrosoftTodoColumnAction.Retry -> paging.retry()
            is MicrosoftTodoColumnAction.Search -> paging.search(action.query)
            is MicrosoftTodoColumnAction.Select -> {
                if (!state().loadingColumns) {
                    selectionJob?.cancel()
                    selectionJob = scope.launch { select(action.id) }
                }
            }
        }
    }

    fun close() {
        generation++
        selectionJob?.cancel()
        selectionJob = null
        paging.close()
        update { it.copy(columnPickerVisible = false, loadingColumns = false) }
    }

    private fun open() {
        val current = state()
        val workspace = current.workspaceId ?: return
        val board = current.selectedBoardId ?: return
        if (current.isLoading) return
        generation++
        paging.open(workspace, board)
        update { it.copy(columnPickerVisible = true) }
    }

    suspend fun load(
        workspaceId: Int,
        boardId: Int,
        preferredName: String?,
    ) {
        close()
        val token = generation
        val capturedOwner = repository.collectionOwner.first()
        update { it.copy(columns = emptyList(), selectedColumnName = null, loadingColumns = preferredName != null, error = null) }
        if (preferredName == null) return
        if (capturedOwner == null) {
            fail(AppError.Authentication("Sign in again to select a destination."))
            return
        }
        val result = repository.named(workspaceId, boardId, preferredName, capturedOwner)
        if (!owns(token, capturedOwner, workspaceId, boardId)) return
        when (result) {
            is Outcome.Success -> publishColumn(result.value?.takeUnless { it.isArchive })
            is Outcome.Failure -> fail(result.error)
        }
    }

    private suspend fun select(columnId: Int) {
        val current = state()
        if (current.loadingColumns || !current.columnPickerVisible) return
        val workspace = current.workspaceId ?: return
        val board = current.selectedBoardId ?: return
        val token = generation
        val capturedOwner = repository.collectionOwner.first()
        update { it.copy(loadingColumns = true, error = null) }
        val result = paging.detail(columnId)
        if (!owns(token, capturedOwner, workspace, board)) return
        when (result) {
            is Outcome.Success -> {
                close()
                publishColumn(result.value)
            }
            is Outcome.Failure -> fail(result.error)
        }
    }

    suspend fun validate(): MicrosoftTodoImportOptions? {
        val current = state()
        val selected = validatedDestination(current) ?: return null
        val options = selected.first
        val column = selected.second
        val token = generation
        val capturedOwner = repository.collectionOwner.first()
        if (capturedOwner == null) return null
        val result = repository.detail(options.workspaceId, options.boardId, column.id, capturedOwner)
        if (!owns(token, capturedOwner, options.workspaceId, options.boardId) || state().toOptions() != options) return null
        return when (result) {
            is Outcome.Success ->
                if (result.value == column && !result.value.isArchive) {
                    options
                } else {
                    fail(AppError.Conflict("The destination column changed. Choose it again."))
                    null
                }
            is Outcome.Failure -> {
                fail(result.error)
                null
            }
        }
    }

    private fun validatedDestination(current: MicrosoftTodoImportDestination): Pair<MicrosoftTodoImportOptions, KanbanColumn>? {
        val options = current.toOptions() ?: return null
        return current.selectedColumn?.let { options to it }
    }

    private suspend fun owns(
        token: Long,
        captured: CollectionOwner?,
        workspace: Int,
        board: Int,
    ): Boolean {
        val transportOwner = repository.collectionOwner.first()
        return token == generation &&
            captured != null &&
            captured == transportOwner &&
            state().workspaceId == workspace &&
            state().selectedBoardId == board
    }

    private fun publishColumn(column: KanbanColumn?) {
        update { it.copy(columns = listOfNotNull(column), selectedColumnName = column?.columnName, loadingColumns = false, error = null) }
    }

    private fun fail(error: AppError) {
        close()
        update { it.copy(columns = emptyList(), selectedColumnName = null, loadingColumns = false, error = error) }
    }
}
