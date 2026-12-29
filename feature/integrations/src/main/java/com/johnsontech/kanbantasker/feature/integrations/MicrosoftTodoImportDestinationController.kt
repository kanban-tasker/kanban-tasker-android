package com.johnsontech.kanbantasker.feature.integrations

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import com.johnsontech.kanbantasker.core.model.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import javax.inject.Inject

sealed interface MicrosoftTodoImportDestinationAction {
    data class Catalog(
        val action: MicrosoftTodoCatalogAction,
    ) : MicrosoftTodoImportDestinationAction

    data class Columns(
        val action: MicrosoftTodoColumnAction,
    ) : MicrosoftTodoImportDestinationAction

    data object Refresh : MicrosoftTodoImportDestinationAction

    data class SelectWorkspace(
        val workspaceId: Int,
    ) : MicrosoftTodoImportDestinationAction

    data class SelectBoard(
        val boardId: Int,
        val expectedWindow: com.johnsontech.kanbantasker.core.ui.BoardChoiceState? = null,
    ) : MicrosoftTodoImportDestinationAction

    data class SelectColumn(
        val columnName: String,
    ) : MicrosoftTodoImportDestinationAction

    data class SelectPriority(
        val priority: Priority,
    ) : MicrosoftTodoImportDestinationAction

    data class SetMapImportantToHigh(
        val enabled: Boolean,
    ) : MicrosoftTodoImportDestinationAction

    data class SetPreserveDates(
        val enabled: Boolean,
    ) : MicrosoftTodoImportDestinationAction
}

data class MicrosoftTodoImportDestinationDraft(
    val workspaceId: Int? = null,
    val boardId: Int? = null,
    val columnName: String? = null,
    val priority: Priority = Priority.NONE,
    val mapImportantToHigh: Boolean = true,
    val preserveDates: Boolean = true,
)

@Suppress("TooManyFunctions")
class MicrosoftTodoImportDestinationController
    @Inject
    constructor(
        private val boardRepository: BoardRepository,
        private val workspaceRepository: WorkspaceRepository,
        private val columnCatalog: ColumnCatalogRepository? = null,
        private val workspaceCatalog: WorkspaceCatalogRepository? = null,
        private val boardCatalog: BoardCatalogRepository? = null,
    ) {
        private val mutableState = MutableStateFlow(MicrosoftTodoImportDestination())
        private val generation = GenerationGuard()
        private var retryOperation: DestinationRetryOperation? = null
        private var columnChoices: MicrosoftTodoColumnChoices? = null
        private var catalogChoices: MicrosoftTodoCatalogChoices? = null
        val state: StateFlow<MicrosoftTodoImportDestination> = mutableState.asStateFlow()

        fun attach(scope: CoroutineScope) {
            if (columnChoices ==
                null
            ) {
                columnChoices = columnCatalog?.let { MicrosoftTodoColumnChoices(it, scope, { mutableState.value }, ::update) }
            }
            if (catalogChoices == null && workspaceCatalog != null && boardCatalog != null) {
                catalogChoices =
                    MicrosoftTodoCatalogChoices(workspaceCatalog, boardCatalog, scope, { mutableState.value }, ::update) {
                        workspace,
                        board,
                        name,
                        ->
                        columnChoices?.load(workspace, board, name)
                    }
            }
        }

        fun columnAction(action: MicrosoftTodoColumnAction) = columnChoices?.action(action)

        fun catalogAction(action: MicrosoftTodoCatalogAction) = catalogChoices?.action(action)

        fun close() {
            generation.advance()
            columnChoices?.close()
            catalogChoices?.close()
        }

        suspend fun validatedOptions(): MicrosoftTodoImportOptions? {
            if (catalogChoices?.validate() == false) return null
            return if (columnChoices != null) columnChoices?.validate() else requireOptions()
        }

        suspend fun open(draft: MicrosoftTodoImportDestinationDraft? = null) {
            catalogChoices?.let {
                columnChoices?.close()
                it.open(draft, workspaceRepository.selectedWorkspaceId.value)
                return
            }
            val token = generation.advance()
            val workspaces = workspaceRepository.workspaces.first().filter { it.archivedAt == null }
            val preferredWorkspaceId =
                draft?.workspaceId?.takeIf { id -> workspaces.any { it.id == id } }
                    ?: workspaceRepository.selectedWorkspaceId.value?.takeIf { id -> workspaces.any { it.id == id } }
                    ?: workspaces.firstOrNull()?.id
            mutableState.value =
                MicrosoftTodoImportDestination(
                    workspaceId = preferredWorkspaceId,
                    workspaces = workspaces,
                    priority = draft?.priority ?: Priority.NONE,
                    mapImportantToHigh = draft?.mapImportantToHigh ?: true,
                    preserveDates = draft?.preserveDates ?: true,
                    columnChoices = mutableState.value.columnChoices,
                    loadingBoards = preferredWorkspaceId != null,
                    error =
                        if (preferredWorkspaceId == null) {
                            AppError.Validation("Create or restore a workspace before importing.")
                        } else {
                            null
                        },
                )
            retryOperation = null
            if (preferredWorkspaceId != null) {
                loadBoards(
                    workspaceId = preferredWorkspaceId,
                    token = token,
                    preferredBoardId = draft?.boardId,
                    preferredColumnName = draft?.columnName,
                )
            }
        }

        suspend fun refresh() {
            open(mutableState.value.toDraft())
        }

        suspend fun retry() {
            if (catalogChoices != null && mutableState.value.selectedBoardId == null) {
                catalogChoices?.action(MicrosoftTodoCatalogAction.Open(MicrosoftTodoCatalogPicker.WORKSPACE))
                return
            }
            val operation = retryOperation
            if (operation == null) {
                columnChoices?.action(MicrosoftTodoColumnAction.Open)
                return
            }
            retryOperation = null
            when (operation) {
                is DestinationRetryOperation.RefreshBoards ->
                    loadBoards(
                        workspaceId = operation.workspaceId,
                        token = generation.advance(),
                        preferredBoardId = operation.preferredBoardId,
                        preferredColumnName = operation.preferredColumnName,
                    )
                is DestinationRetryOperation.LoadColumns ->
                    loadColumns(
                        workspaceId = operation.workspaceId,
                        boardId = operation.boardId,
                        token = generation.advance(),
                        preferredColumnName = operation.preferredColumnName,
                    )
            }
        }

        suspend fun selectWorkspace(workspaceId: Int) {
            catalogChoices?.let {
                it.selectWorkspace(workspaceId)
                return
            }
            val destination = mutableState.value
            if (destination.workspaces.none { it.id == workspaceId } || destination.workspaceId == workspaceId) return
            val token = generation.advance()
            update {
                it.copy(
                    workspaceId = workspaceId,
                    boards = emptyList(),
                    selectedBoardId = null,
                    columns = emptyList(),
                    selectedColumnName = null,
                    loadingBoards = true,
                    loadingColumns = false,
                    error = null,
                )
            }
            retryOperation = null
            loadBoards(workspaceId, token, preferredBoardId = null, preferredColumnName = null)
        }

        fun dismissError() {
            retryOperation = null
            update { it.copy(error = null) }
        }

        suspend fun selectBoard(
            boardId: Int,
            expectedWindow: com.johnsontech.kanbantasker.core.ui.BoardChoiceState? = null,
        ) {
            catalogChoices?.let {
                it.selectBoard(boardId, expectedWindow = expectedWindow)
                return
            }
            val destination = mutableState.value
            val workspaceId = destination.workspaceId ?: return
            if (destination.boards.none { it.id == boardId }) return
            val token = generation.advance()
            update {
                it.copy(
                    selectedBoardId = boardId,
                    columns = emptyList(),
                    selectedColumnName = null,
                    loadingColumns = true,
                    error = null,
                )
            }
            retryOperation = null
            loadColumns(workspaceId, boardId, token, preferredColumnName = null)
        }

        fun selectColumn(columnName: String) {
            retryOperation = null
            update { destination ->
                if (destination.columns.none { it.columnName == columnName }) {
                    destination
                } else {
                    destination.copy(selectedColumnName = columnName, error = null)
                }
            }
        }

        fun selectPriority(priority: Priority) {
            retryOperation = null
            update { it.copy(priority = priority, error = null) }
        }

        fun setMapImportantToHigh(enabled: Boolean) {
            retryOperation = null
            update { it.copy(mapImportantToHigh = enabled, error = null) }
        }

        fun setPreserveDates(enabled: Boolean) {
            retryOperation = null
            update { it.copy(preserveDates = enabled, error = null) }
        }

        fun requireOptions(): MicrosoftTodoImportOptions? =
            mutableState.value.toOptions().also { options ->
                if (options == null) {
                    retryOperation = null
                    update {
                        it.copy(
                            error = AppError.Validation("Select an active board and column before importing."),
                        )
                    }
                }
            }

        private suspend fun loadBoards(
            workspaceId: Int,
            token: Long,
            preferredBoardId: Int?,
            preferredColumnName: String?,
        ) {
            update { it.copy(loadingBoards = true, error = null) }
            when (val result = boardRepository.refresh(workspaceId)) {
                is Outcome.Failure ->
                    if (owns(token, workspaceId)) {
                        retryOperation =
                            DestinationRetryOperation.RefreshBoards(
                                workspaceId,
                                preferredBoardId,
                                preferredColumnName,
                            )
                        update { it.copy(loadingBoards = false, error = result.error) }
                    }
                is Outcome.Success -> {
                    if (!owns(token, workspaceId)) return
                    val boards = result.value.filter { it.archivedAt == null }.sortedBy { it.name.lowercase() }
                    val retainedBoardId = preferredBoardId?.takeIf { id -> boards.any { it.id == id } }
                    update {
                        it.copy(
                            boards = boards,
                            selectedBoardId = retainedBoardId,
                            loadingBoards = false,
                            loadingColumns = retainedBoardId != null,
                            error =
                                if (boards.isEmpty()) {
                                    AppError.Validation("Create an active board before importing.")
                                } else {
                                    null
                                },
                        )
                    }
                    retryOperation = null
                    if (retainedBoardId != null) {
                        loadColumns(workspaceId, retainedBoardId, token, preferredColumnName)
                    }
                }
            }
        }

        private suspend fun loadColumns(
            workspaceId: Int,
            boardId: Int,
            token: Long,
            preferredColumnName: String?,
        ) {
            columnChoices?.let {
                it.load(workspaceId, boardId, preferredColumnName)
                return
            }
            when (val result = boardRepository.refreshBoard(workspaceId, boardId)) {
                is Outcome.Failure ->
                    if (owns(token, workspaceId, boardId)) {
                        retryOperation =
                            DestinationRetryOperation.LoadColumns(
                                workspaceId,
                                boardId,
                                preferredColumnName,
                            )
                        update { it.copy(loadingColumns = false, error = result.error) }
                    }
                is Outcome.Success -> {
                    if (!owns(token, workspaceId, boardId)) return
                    val columns =
                        result.value.columns
                            .filterNot { it.isArchive }
                            .sortedBy { it.position }
                    val retainedColumn = preferredColumnName?.takeIf { name -> columns.any { it.columnName == name } }
                    update {
                        it.copy(
                            columns = columns,
                            selectedColumnName = retainedColumn,
                            loadingColumns = false,
                            error =
                                if (columns.isEmpty()) {
                                    AppError.Validation("The selected board has no active columns.")
                                } else {
                                    null
                                },
                        )
                    }
                    retryOperation = null
                }
            }
        }

        private fun owns(
            token: Long,
            workspaceId: Int,
            boardId: Int? = null,
        ): Boolean =
            generation.owns(token) &&
                mutableState.value.workspaceId == workspaceId &&
                (boardId == null || mutableState.value.selectedBoardId == boardId)

        private fun update(transform: (MicrosoftTodoImportDestination) -> MicrosoftTodoImportDestination) {
            mutableState.value = transform(mutableState.value)
        }
    }

private sealed interface DestinationRetryOperation {
    data class RefreshBoards(
        val workspaceId: Int,
        val preferredBoardId: Int?,
        val preferredColumnName: String?,
    ) : DestinationRetryOperation

    data class LoadColumns(
        val workspaceId: Int,
        val boardId: Int,
        val preferredColumnName: String?,
    ) : DestinationRetryOperation
}

private fun MicrosoftTodoImportDestination.toDraft(): MicrosoftTodoImportDestinationDraft =
    MicrosoftTodoImportDestinationDraft(
        workspaceId = workspaceId,
        boardId = selectedBoardId,
        columnName = selectedColumnName,
        priority = priority,
        mapImportantToHigh = mapImportantToHigh,
        preserveDates = preserveDates,
    )
