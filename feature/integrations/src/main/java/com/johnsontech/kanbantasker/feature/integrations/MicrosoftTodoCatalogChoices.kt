package com.johnsontech.kanbantasker.feature.integrations

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.BoardChoicePaging
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoicePaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class MicrosoftTodoCatalogPicker { WORKSPACE, BOARD }

sealed interface MicrosoftTodoCatalogAction {
    data class Open(
        val picker: MicrosoftTodoCatalogPicker,
    ) : MicrosoftTodoCatalogAction

    data object Close : MicrosoftTodoCatalogAction

    data object More : MicrosoftTodoCatalogAction

    data object Earlier : MicrosoftTodoCatalogAction

    data object StartWorkspaces : MicrosoftTodoCatalogAction

    data class ObserveWorkspace(
        val viewport: com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceViewport,
    ) : MicrosoftTodoCatalogAction

    data class Observe(
        val viewport: com.johnsontech.kanbantasker.core.ui.BoardChoiceViewport,
    ) : MicrosoftTodoCatalogAction

    data object Retry : MicrosoftTodoCatalogAction

    data class Search(
        val query: String,
    ) : MicrosoftTodoCatalogAction
}

internal class MicrosoftTodoCatalogChoices(
    private val workspaces: WorkspaceCatalogRepository,
    private val boards: BoardCatalogRepository,
    scope: CoroutineScope,
    private val state: () -> MicrosoftTodoImportDestination,
    private val update: ((MicrosoftTodoImportDestination) -> MicrosoftTodoImportDestination) -> Unit,
    private val loadColumns: suspend (Int, Int, String?) -> Unit,
) {
    private val workspacePages = WorkspaceChoicePaging(workspaces, scope)
    private val boardPages = BoardChoicePaging(boards, scope)
    private var generation = 0L
    private var owner: CollectionOwner? = null

    init {
        update { it.copy(workspaceChoices = workspacePages.state.value, boardChoices = boardPages.state.value) }
        scope.launch { workspacePages.state.collect { page -> update { it.copy(workspaceChoices = page) } } }
        scope.launch { boardPages.state.collect { page -> update { it.copy(boardChoices = page) } } }
        scope.launch {
            workspaces.collectionOwner.collect { next ->
                if (owner != null && owner != next) {
                    close()
                    update {
                        it.copy(
                            workspaceId = null,
                            workspaces = emptyList(),
                            boards = emptyList(),
                            selectedBoardId = null,
                            columns = emptyList(),
                            selectedColumnName = null,
                            loadingBoards = false,
                        )
                    }
                }
                owner = next
            }
        }
    }

    fun close() {
        generation++
        workspacePages.close()
        boardPages.close()
        update { it.copy(catalogPicker = null, loadingBoards = false) }
    }

    fun action(action: MicrosoftTodoCatalogAction) {
        when (action) {
            is MicrosoftTodoCatalogAction.Open -> openPicker(action.picker)
            MicrosoftTodoCatalogAction.Close -> close()
            MicrosoftTodoCatalogAction.More -> route(workspacePages::loadMore, boardPages::loadMore)
            MicrosoftTodoCatalogAction.Earlier -> route(workspacePages::loadEarlier, boardPages::loadEarlier)
            MicrosoftTodoCatalogAction.StartWorkspaces -> route(workspacePages::startOfList, {})
            is MicrosoftTodoCatalogAction.ObserveWorkspace, is MicrosoftTodoCatalogAction.Observe -> observe(action)
            MicrosoftTodoCatalogAction.Retry -> route(workspacePages::retry, boardPages::retry)
            is MicrosoftTodoCatalogAction.Search -> route({ workspacePages.search(action.query) }, { boardPages.search(action.query) })
        }
    }

    private fun observe(action: MicrosoftTodoCatalogAction) {
        when (action) {
            is MicrosoftTodoCatalogAction.ObserveWorkspace -> workspacePages.observe(action.viewport)
            is MicrosoftTodoCatalogAction.Observe -> boardPages.observe(action.viewport)
            else -> Unit
        }
    }

    private fun route(
        workspace: () -> Unit,
        board: () -> Unit,
    ) {
        if (state().loadingBoards) return
        when (state().catalogPicker) {
            MicrosoftTodoCatalogPicker.WORKSPACE -> workspace()
            MicrosoftTodoCatalogPicker.BOARD -> board()
            null -> Unit
        }
    }

    private fun openPicker(picker: MicrosoftTodoCatalogPicker) {
        if (state().isLoading) return
        close()
        when (picker) {
            MicrosoftTodoCatalogPicker.WORKSPACE -> workspacePages.open()
            MicrosoftTodoCatalogPicker.BOARD -> boardPages.open(state().workspaceId ?: return)
        }
        update { it.copy(catalogPicker = picker, columnPickerVisible = false, error = null) }
    }

    suspend fun open(
        draft: MicrosoftTodoImportDestinationDraft?,
        currentWorkspace: Int?,
    ) {
        close()
        update { old ->
            MicrosoftTodoImportDestination(
                priority = draft?.priority ?: old.priority,
                mapImportantToHigh = draft?.mapImportantToHigh ?: old.mapImportantToHigh,
                preserveDates = draft?.preserveDates ?: old.preserveDates,
                columnChoices = old.columnChoices,
                workspaceChoices = old.workspaceChoices,
                boardChoices = old.boardChoices,
            )
        }
        val workspace = draft?.workspaceId ?: currentWorkspace
        if (workspace == null) {
            openPicker(MicrosoftTodoCatalogPicker.WORKSPACE)
            return
        }
        selectWorkspace(workspace, draft)
    }

    suspend fun selectWorkspace(
        id: Int,
        draft: MicrosoftTodoImportDestinationDraft? = null,
    ) {
        if (state().loadingBoards) return
        val token = ++generation
        val captured = workspaces.collectionOwner.first()
        if (!owns(token, captured)) return
        update { it.copy(loadingBoards = true, error = null) }
        val result = workspaces.metadata(id, captured)
        if (!owns(token, captured)) return
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success -> {
                if (result.value.id != id || result.value.archivedAt != null) {
                    fail(AppError.NotFound())
                    return
                }
                close()
                update {
                    it.copy(
                        workspaceId = id,
                        workspaces = listOf(result.value),
                        boards = emptyList(),
                        selectedBoardId = null,
                        columns = emptyList(),
                        selectedColumnName = null,
                        loadingColumns = false,
                        error = null,
                    )
                }
                draft?.boardId?.let { selectBoard(it, draft.columnName) }
            }
        }
    }

    suspend fun selectBoard(
        id: Int,
        preferredColumn: String? = null,
        expectedWindow: com.johnsontech.kanbantasker.core.ui.BoardChoiceState? = null,
    ) {
        if (!canBeginBoardChoice(state(), matchesWindow(expectedWindow, id))) return
        val workspace = requireNotNull(state().workspaceId)
        val token = ++generation
        val captured = workspaces.collectionOwner.first()
        if (!matchesWindow(expectedWindow, id) || !owns(token, captured)) return
        update { it.copy(loadingBoards = true, error = null) }
        val result = boards.metadata(workspace, id, captured)
        if (!owns(token, captured) || state().workspaceId != workspace || !matchesWindow(expectedWindow, id)) return
        val failure = boardChoiceSelectionFailure(result, workspace, id)
        if (failure != null) {
            fail(failure)
        } else {
            val board = (result as Outcome.Success).value
            close()
            update {
                it.copy(
                    boards = listOf(board),
                    selectedBoardId = id,
                    columns = emptyList(),
                    selectedColumnName = null,
                    error = null,
                )
            }
            loadColumns(workspace, id, preferredColumn)
        }
    }

    suspend fun validate(): Boolean {
        val original = state().toOptions() ?: return false
        val token = generation
        val captured = workspaces.collectionOwner.first()
        if (!owns(token, captured)) return false
        val workspace = workspaces.metadata(original.workspaceId, captured)
        if (!acceptValidation(
                token,
                captured,
                original == state().toOptions(),
                workspace.matchesWorkspace(original.workspaceId),
                workspace,
            )
        ) {
            return false
        }
        val board = boards.metadata(original.workspaceId, original.boardId, captured)
        return acceptValidation(
            token,
            captured,
            original == state().toOptions(),
            board.matchesBoard(original.workspaceId, original.boardId),
            board,
        )
    }

    private fun matchesWindow(
        expected: com.johnsontech.kanbantasker.core.ui.BoardChoiceState?,
        id: Int,
    ): Boolean {
        if (expected == null) return true
        val current = boardPages.state.value
        val sameWindow = current.readerGeneration == expected.readerGeneration && current.publication == expected.publication
        return state().catalogPicker == MicrosoftTodoCatalogPicker.BOARD &&
            current.workspaceId == expected.workspaceId &&
            sameWindow &&
            current.items.any { it.id == id }
    }

    private suspend fun acceptValidation(
        token: Long,
        captured: CollectionOwner?,
        unchanged: Boolean,
        valid: Boolean,
        result: Outcome<*>,
    ): Boolean {
        if (!unchanged || !owns(token, captured)) return false
        if (!valid) fail((result as? Outcome.Failure)?.error ?: AppError.NotFound())
        return valid
    }

    private suspend fun owns(
        token: Long,
        captured: CollectionOwner?,
    ): Boolean {
        val transportOwner = workspaces.collectionOwner.first()
        return token == generation && captured != null && captured == transportOwner
    }

    private fun fail(error: AppError) {
        close()
        update {
            it.copy(
                selectedBoardId = null,
                boards = emptyList(),
                columns = emptyList(),
                selectedColumnName = null,
                loadingColumns = false,
                error = error,
            )
        }
    }
}

private fun canBeginBoardChoice(
    state: MicrosoftTodoImportDestination,
    matchesWindow: Boolean,
) = matchesWindow && !state.isLoading && state.workspaceId != null

private fun boardChoiceSelectionFailure(
    result: Outcome<Board>,
    workspace: Int,
    board: Int,
): AppError? =
    when (result) {
        is Outcome.Failure -> result.error
        is Outcome.Success -> if (result.matchesBoard(workspace, board)) null else AppError.NotFound()
    }

private fun Outcome<Board>.matchesBoard(
    workspace: Int,
    board: Int,
): Boolean = this is Outcome.Success && value.id == board && value.workspaceId == workspace && value.archivedAt == null

private fun Outcome<Workspace>.matchesWorkspace(workspace: Int): Boolean =
    this is Outcome.Success && value.id == workspace && value.archivedAt == null
