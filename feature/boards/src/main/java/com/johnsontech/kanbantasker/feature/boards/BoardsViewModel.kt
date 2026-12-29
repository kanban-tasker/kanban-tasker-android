package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoicePaging
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

data class BoardsUiState(
    val workspaceId: Int? = null,
    val workspaces: List<Workspace> = emptyList(),
    val boards: List<Board> = emptyList(),
    val search: String = "",
    val loading: Boolean = true,
    val editor: BoardEditorState = BoardEditorState(),
    val error: AppError? = null,
    val retryAction: BoardsRetryAction? = null,
    val catalog: BoardCatalogState? = null,
    val detail: BoardCatalogDetailState = BoardCatalogDetailState(),
    val workspaceChoices: WorkspaceChoiceState? = null,
) {
    val selectedWorkspace: Workspace? get() = workspaces.firstOrNull { it.id == workspaceId }
    val libraryBoards: List<BoardCatalogItem>
        get() =
            catalog?.items ?: visibleBoards.map { board ->
                BoardCatalogItem(
                    board.id,
                    board.workspaceId ?: requireNotNull(workspaceId),
                    board.name,
                    board.notes.orEmpty(),
                    legacyDetails = board,
                )
            }
    val visibleBoards: List<Board>
        get() =
            if (search.isBlank()) {
                boards
            } else {
                boards.filter { board ->
                    board.name.contains(search, ignoreCase = true) ||
                        board.notes.orEmpty().contains(search, ignoreCase = true)
                }
            }
}

@HiltViewModel
@Suppress("TooManyFunctions")
class BoardsViewModel
    @Inject
    constructor(
        private val boardRepository: BoardRepository,
        private val workspaceRepository: WorkspaceRepository,
        savedStateHandle: SavedStateHandle,
        private val catalogRepository: BoardCatalogRepository,
        workspaceCatalogRepository: WorkspaceCatalogRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(BoardsUiState(workspaceChoices = WorkspaceChoiceState()))
        private val editorSavedState = BoardEditorSavedState(savedStateHandle)
        private val workspaceGeneration = GenerationGuard()
        private val editorOwnership = GenerationGuard()
        private val selectionGeneration = GenerationGuard()
        private val detailGeneration = GenerationGuard()
        private val workspaceChoices = WorkspaceChoicePaging(workspaceCatalogRepository, viewModelScope)
        private val catalog =
            BoardCatalogPaging(catalogRepository, workspaceRepository.selectedWorkspaceId, viewModelScope, ::onCatalogScope)
        val state: StateFlow<BoardsUiState> = mutableState.asStateFlow()

        init {
            observeWorkspaces()
            observeBoards()
            viewModelScope.launch {
                workspaceChoices.state.collect { choices -> mutableState.value = mutableState.value.copy(workspaceChoices = choices) }
            }
        }

        fun openWorkspaceChoices() = workspaceChoices.open()

        fun closeWorkspaceChoices() = workspaceChoices.close()

        fun searchWorkspaceChoices(query: String) = workspaceChoices.search(query)

        fun loadMoreWorkspaceChoices() = workspaceChoices.loadMore()

        fun retryWorkspaceChoices() = workspaceChoices.retry()

        fun workspaceChoiceActions() = workspaceChoices.actions()

        fun refresh(workspaceId: Int? = null) {
            val targetWorkspaceId = workspaceId ?: mutableState.value.workspaceId ?: return
            val workspaceToken = workspaceGeneration.current()
            if (!ownsWorkspace(workspaceToken, targetWorkspaceId)) return
            catalog.refresh()
            restoreEditorMetadata()
            mutableState.value.detail.selection
                ?.let(::inspectBoard)
        }

        fun loadMore() = catalog.loadMore()

        fun startOfList() = catalog.beginning()

        fun rememberViewport(viewport: BoardCatalogViewport) = catalog.rememberViewport(viewport)

        fun selectWorkspace(workspaceId: Int) {
            if (workspaceId == mutableState.value.workspaceId) return
            val selectionToken = selectionGeneration.advance()
            mutableState.value = mutableState.value.copy(error = null, retryAction = null)
            viewModelScope.launch {
                if (!selectionGeneration.owns(selectionToken)) return@launch
                when (val result = workspaceRepository.select(workspaceId)) {
                    is Outcome.Success -> Unit
                    is Outcome.Failure ->
                        if (selectionGeneration.owns(selectionToken)) {
                            mutableState.value =
                                mutableState.value.copy(
                                    error = result.error,
                                    retryAction = BoardsRetryAction.SelectWorkspace(workspaceId),
                                )
                        }
                }
            }
        }

        fun setSearch(value: String) {
            catalog.search(value)
        }

        fun openCreate() {
            if (catalog.currentScope == null) return
            if (catalog.state.value.error
                    .isCatalogDenial()
            ) {
                return
            }
            editorOwnership.advance()
            updateEditor(BoardEditorState.create())
        }

        fun openEdit(board: Board) {
            editorOwnership.advance()
            updateEditor(BoardEditorState.edit(board))
        }

        fun openCatalogEdit(board: BoardCatalogItem) {
            val owned = catalog.currentScope ?: return
            if (board.workspaceId != owned.workspaceId) return
            val token = editorOwnership.advance()
            viewModelScope.launch {
                val result = catalogRepository.metadata(owned.workspaceId, board.id, owned.owner)
                if (catalog.currentScope != owned || !editorOwnership.owns(token)) return@launch
                when (result) {
                    is Outcome.Success -> openEdit(result.value)
                    is Outcome.Failure -> {
                        if (result.error.isCatalogDenial()) catalog.rejectContent(result.error)
                        mutableState.value = mutableState.value.copy(error = result.error)
                    }
                }
            }
        }

        fun inspectBoard(board: BoardCatalogItem) {
            val owned = catalog.currentScope ?: return
            if (board.workspaceId != owned.workspaceId) return
            val token = detailGeneration.advance()
            mutableState.value = mutableState.value.copy(detail = BoardCatalogDetailState(selection = board, loading = true))
            viewModelScope.launch {
                val result = catalogRepository.metadata(owned.workspaceId, board.id, owned.owner)
                if (catalog.currentScope != owned || !detailGeneration.owns(token)) return@launch
                if (result is Outcome.Failure && result.error.isCatalogDenial()) {
                    catalog.rejectContent(result.error)
                    return@launch
                }
                val detail =
                    when (result) {
                        is Outcome.Success -> BoardCatalogDetailState(selection = board, board = result.value)
                        is Outcome.Failure -> BoardCatalogDetailState(selection = board, error = result.error)
                    }
                mutableState.value = mutableState.value.copy(detail = detail)
            }
        }

        fun dismissEditor() {
            if (mutableState.value.editor.submitting) return
            editorOwnership.advance()
            updateEditor(BoardEditorState())
        }

        fun updateEditorName(value: String) = updateEditor { copy(name = value) }

        fun updateEditorDescription(value: String) = updateEditor { copy(description = value) }

        fun submitEditor() {
            val workspaceId = mutableState.value.workspaceId ?: return
            val editor = mutableState.value.editor
            if (!editor.visible || !editor.canSubmit) return
            val workspaceToken = workspaceGeneration.current()
            val editorOwner = editorOwnership.current()
            updateEditor(editor.copy(submitting = true, error = null, uncertainCreate = editor.isCreate))
            viewModelScope.launch { persistEditor(workspaceId, workspaceToken, editorOwner, editor) }
        }

        fun archive(boardId: Int) {
            val workspaceId = mutableState.value.workspaceId ?: return
            val workspaceToken = workspaceGeneration.current()
            mutableState.value = mutableState.value.copy(error = null, retryAction = null)
            viewModelScope.launch {
                if (!ownsWorkspace(workspaceToken, workspaceId)) return@launch
                when (val result = boardRepository.archiveBoard(workspaceId, boardId)) {
                    is Outcome.Success -> if (ownsWorkspace(workspaceToken, workspaceId)) acceptBoardRemoval(boardId)
                    is Outcome.Failure ->
                        if (ownsWorkspace(workspaceToken, workspaceId)) {
                            mutableState.value =
                                mutableState.value.copy(
                                    error = result.error,
                                    retryAction = BoardsRetryAction.Archive(boardId),
                                )
                        }
                }
            }
        }

        private fun acceptBoardRemoval(boardId: Int) {
            if (mutableState.value.detail.selection
                    ?.id == boardId
            ) {
                detailGeneration.advance()
                mutableState.value = mutableState.value.copy(detail = BoardCatalogDetailState())
            }
            catalog.refresh(excludingBoardId = boardId)
        }

        fun clearError() {
            val current = mutableState.value
            mutableState.value =
                current.copy(error = null, retryAction = null, editor = current.editor.copy(error = null))
        }

        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        private fun observeWorkspaces() {
            viewModelScope.launch {
                val owned =
                    catalogRepository.collectionOwner.flatMapLatest { owner ->
                        if (owner == null) {
                            flowOf(null to emptyList())
                        } else {
                            workspaceRepository.workspaces.map { owner to it }
                        }
                    }
                combine(catalog.state, owned) { page, (owner, workspaces) ->
                    if (!page.error.isCatalogDenial() && owner != null && owner == catalog.currentScope?.owner) {
                        workspaces.filter { it.archivedAt == null }
                    } else {
                        emptyList()
                    }
                }.collect { workspaces ->
                    mutableState.value = mutableState.value.copy(workspaces = workspaces)
                }
            }
        }

        private fun onCatalogScope(next: BoardCatalogScope?) {
            workspaceGeneration.advance()
            editorOwnership.advance()
            detailGeneration.advance()
            selectionGeneration.advance()
            if (next != null) editorSavedState.bindOwner("${next.owner.environment}:${next.owner.accountId}")
            val restored = next?.let { editorSavedState.restore(it.workspaceId, emptyList()) } ?: BoardEditorState()
            mutableState.value =
                mutableState.value.copy(
                    workspaceId = next?.workspaceId,
                    workspaces = emptyList(),
                    boards = emptyList(),
                    search = "",
                    loading = next != null,
                    editor = restored.copy(metadataPending = restored.original != null),
                    detail = BoardCatalogDetailState(),
                    error = null,
                    retryAction = null,
                )
            if (next != null && restored.original != null) {
                viewModelScope.launch { restoreEditorMetadata() }
            }
        }

        private fun observeBoards() {
            viewModelScope.launch {
                catalog.state.collect { page ->
                    val current = mutableState.value
                    val denied = page.error.isCatalogDenial()
                    if (denied) {
                        editorOwnership.advance()
                        detailGeneration.advance()
                    }
                    mutableState.value =
                        current.copy(
                            workspaceId = page.workspaceId,
                            boards = page.items.mapNotNull(BoardCatalogItem::legacyDetails),
                            search = page.query,
                            loading = page.loading && page.items.isEmpty(),
                            catalog = page,
                            error = page.error,
                            retryAction = if (page.error != null) BoardsRetryAction.Refresh else null,
                            detail = if (denied) BoardCatalogDetailState() else current.detail,
                            editor = current.editor.withPageAvailability(page),
                        )
                }
            }
        }

        private fun restoreEditorMetadata() {
            val owned = catalog.currentScope ?: return
            val editor = mutableState.value.editor
            val original = editor.original ?: return
            if (!editor.visible || editor.submitting) return
            val token = editorOwnership.current()
            mutableState.value = mutableState.value.copy(editor = editor.copy(metadataPending = true))
            viewModelScope.launch {
                val result = catalogRepository.metadata(owned.workspaceId, original.id, owned.owner)
                if (catalog.currentScope != owned || !editorOwnership.owns(token)) return@launch
                val current = mutableState.value.editor
                val next =
                    when (result) {
                        is Outcome.Success -> current.copy(original = result.value, metadataPending = false)
                        is Outcome.Failure -> current.copy(error = result.error, metadataPending = true)
                    }
                updateEditor(next)
            }
        }

        private suspend fun persistEditor(
            workspaceId: Int,
            workspaceToken: Long,
            editorOwner: Long,
            editor: BoardEditorState,
        ) {
            if (!ownsEditor(workspaceToken, workspaceId, editorOwner)) return
            val result =
                editor.original?.let { board ->
                    boardRepository.updateBoard(
                        workspaceId,
                        board.copy(name = editor.name.trim(), notes = editor.description.trim(), description = editor.description.trim()),
                    )
                } ?: boardRepository.createBoard(workspaceId, editor.name.trim(), editor.description.trim())
            if (!ownsEditor(workspaceToken, workspaceId, editorOwner)) return
            when (result) {
                is Outcome.Success -> {
                    editorOwnership.advance()
                    updateEditor(BoardEditorState())
                    refresh()
                }
                is Outcome.Failure -> {
                    val current = mutableState.value.editor
                    updateEditor(
                        current.copy(
                            submitting = false,
                            error = result.error,
                            uncertainCreate = current.isCreate && result.error.isUncertainMutation(),
                        ),
                    )
                }
            }
        }

        private fun updateEditor(transform: BoardEditorState.() -> BoardEditorState) {
            val editor = mutableState.value.editor
            if (!editor.visible || editor.submitting) return
            updateEditor(editor.transform())
        }

        private fun updateEditor(editor: BoardEditorState) {
            mutableState.value = mutableState.value.copy(editor = editor, error = null, retryAction = null)
            val workspaceId = mutableState.value.workspaceId
            if (editor.visible && workspaceId != null) {
                editorSavedState.persist(workspaceId, editor)
            } else {
                editorSavedState.clear()
            }
        }

        private fun ownsWorkspace(
            workspaceToken: Long,
            workspaceId: Int,
        ): Boolean = workspaceGeneration.owns(workspaceToken) && mutableState.value.workspaceId == workspaceId

        private fun ownsEditor(
            workspaceToken: Long,
            workspaceId: Int,
            editorOwner: Long,
        ): Boolean = editorOwnership.owns(editorOwner) && ownsWorkspace(workspaceToken, workspaceId)
    }

private fun AppError?.isCatalogDenial(): Boolean =
    this is AppError.Access || this is AppError.Authentication || this is AppError.NotFound || this is AppError.FeatureDenied

private fun AppError.isUncertainMutation(): Boolean = this is AppError.Network || this is AppError.Unexpected || this is AppError.Storage

private fun BoardEditorState.withPageAvailability(page: BoardCatalogState): BoardEditorState =
    when {
        page.error.isCatalogDenial() -> copy(metadataPending = true)
        original == null && !page.loading && page.error == null -> copy(metadataPending = false)
        else -> this
    }
