package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.BoardChoicePaging
import com.johnsontech.kanbantasker.core.ui.ColumnChoiceActions
import com.johnsontech.kanbantasker.core.ui.ColumnChoicePaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** On-demand conversion destinations. Selection always reads exact metadata under the initiating owner. */
internal class ListConversionChoices(
    private val repositories: ListConversionRepositories,
    private val scope: CoroutineScope,
) {
    private val boards = BoardChoicePaging(repositories.boards, scope)
    private val columns = ColumnChoicePaging(repositories.columns, scope)
    private val mutableState = MutableStateFlow(ListConversionChoicesState())
    val state = mutableState.asStateFlow()
    val boardState = boards.state
    val columnState = columns.state
    val boardActions = BoardChoiceActions(boards::search, boards::loadMore, boards::retry, boards::loadEarlier, boards::observe)
    val columnActions = ColumnChoiceActions(columns::search, columns::loadMore, columns::retry)
    private var generation = 0L
    private var job: Job? = null

    init {
        scope.launch {
            repositories.lists.collectionOwner.collect { next ->
                if (state.value.owner != null && state.value.owner != next) close()
            }
        }
    }

    fun begin(
        owner: CollectionOwner,
        workspaceId: Int,
    ) {
        require(workspaceId > 0)
        close()
        mutableState.value = ListConversionChoicesState(owner = owner, workspaceId = workspaceId)
    }

    fun close() {
        generation++
        job?.cancel()
        boards.close()
        columns.close()
        mutableState.value = ListConversionChoicesState()
    }

    fun showBoards() {
        val current = state.value
        val workspace = current.workspaceId ?: return
        val owner = current.owner ?: return
        if (current.loading) return
        boards.open(workspace, owner)
        mutableState.value = current.copy(picker = ListConversionPicker.BOARD, failure = null)
    }

    fun showColumns() {
        val current = state.value
        val workspace = current.workspaceId ?: return
        val owner = current.owner ?: return
        val board = current.board ?: return
        if (current.loading) return
        columns.open(workspace, board.id, owner)
        mutableState.value = current.copy(picker = ListConversionPicker.COLUMN, failure = null)
    }

    fun hidePicker() {
        generation++
        job?.cancel()
        boards.close()
        columns.close()
        mutableState.value = state.value.copy(picker = ListConversionPicker.NONE, loading = false)
    }

    fun selectBoard(id: Int) {
        val current = state.value
        if (!current.canSelect(ListConversionPicker.BOARD) || boardState.value.items.none { it.id == id }) return
        val owner = current.owner ?: return
        val workspace = current.workspaceId ?: return
        val token = ++generation
        mutableState.value = current.copy(loading = true, failure = null)
        job =
            scope.launch {
                val result = repositories.boards.metadata(workspace, id, expectedOwner = owner)
                if (!owns(owner, workspace, token)) return@launch
                when (result) {
                    is Outcome.Failure -> fail(result.error)
                    is Outcome.Success -> acceptBoard(result.value, id, workspace)
                }
            }
    }

    fun selectColumn(id: Int) {
        val current = state.value
        if (!current.canSelect(ListConversionPicker.COLUMN) || columnState.value.items.none { it.id == id }) return
        val owner = current.owner ?: return
        val workspace = current.workspaceId ?: return
        val board = current.board ?: return
        val token = ++generation
        mutableState.value = current.copy(loading = true, failure = null)
        job =
            scope.launch {
                val result = repositories.columns.detail(workspace, board.id, id, expectedOwner = owner)
                if (!owns(owner, workspace, token)) return@launch
                when (result) {
                    is Outcome.Failure -> fail(result.error)
                    is Outcome.Success -> acceptColumn(result.value, id, board.id)
                }
            }
    }

    private fun acceptBoard(
        board: Board,
        expectedId: Int,
        workspace: Int,
    ) {
        if (board.id != expectedId || board.workspaceId != workspace || board.archivedAt != null) {
            fail(AppError.NotFound())
            return
        }
        hidePicker()
        mutableState.value = state.value.copy(board = board, column = null, failure = null)
    }

    private fun acceptColumn(
        column: KanbanColumn,
        expectedId: Int,
        boardId: Int,
    ) {
        if (column.id != expectedId || column.boardId != boardId || column.isArchive) {
            fail(AppError.NotFound())
            return
        }
        hidePicker()
        mutableState.value = state.value.copy(column = column, failure = null)
    }

    private suspend fun owns(
        owner: CollectionOwner,
        workspace: Int,
        token: Long,
    ): Boolean {
        val transport = repositories.lists.collectionOwner.first()
        return token == generation && state.value.owner == owner && state.value.workspaceId == workspace && transport == owner
    }

    private fun fail(error: AppError) {
        mutableState.value = state.value.copy(loading = false, failure = error)
    }
}

enum class ListConversionPicker { NONE, BOARD, COLUMN }

internal data class ListConversionChoicesState(
    val owner: CollectionOwner? = null,
    val workspaceId: Int? = null,
    val board: Board? = null,
    val column: KanbanColumn? = null,
    val picker: ListConversionPicker = ListConversionPicker.NONE,
    val loading: Boolean = false,
    val failure: AppError? = null,
)

private fun ListConversionChoicesState.canSelect(picker: ListConversionPicker): Boolean = !loading && this.picker == picker
