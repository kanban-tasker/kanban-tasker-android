package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.TaskList
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ListsUiState(
    val workspaceId: Int? = null,
    val lists: List<TaskList> = emptyList(),
    val boards: List<Board> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val query: String = "",
    val showCompleted: Boolean = true,
    val grouping: ListGrouping = ListGrouping.MANUAL,
    val mutating: Boolean = false,
    val error: AppError? = null,
    val listEditor: ListEditorState? = null,
    val itemEditor: ListItemEditorState? = null,
    val conversionEditor: ListConversionEditorState? = null,
    val conversionCompletionVersion: Long = 0,
    val listDeleteCompletionVersion: Long = 0,
    val editorLoading: Boolean = false,
    val paging: ListsPagingState? = null,
)

enum class ListGrouping { MANUAL, DUE_DATE, TAG }

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ListsViewModel
    @Inject
    constructor(
        private val repository: ListsRepository,
        private val boardRepository: BoardRepository,
        workspaceRepository: WorkspaceRepository,
        private val savedStateHandle: SavedStateHandle,
        private val editorRepositories: ListEditorRepositories? = null,
        featureRepositories: ListFeatureRepositories? = null,
    ) : ViewModel() {
        private val pagingRepositories = featureRepositories?.paging
        private val conversionRepositories = featureRepositories?.conversions
        private val conversionSavedState = ListConversionSavedState(savedStateHandle)
        private val mutableState =
            MutableStateFlow(
                ListsUiState(
                    listEditor = if (editorRepositories == null) restoreListEditor(savedStateHandle) else null,
                    itemEditor = if (editorRepositories == null) restoreItemEditor(savedStateHandle) else null,
                    conversionEditor = if (conversionRepositories == null) conversionSavedState.restore() else null,
                ),
            )
        private val editorOwnerBinding =
            editorRepositories?.let {
                ListEditorOwnerBinding(it.reads, mutableState, savedStateHandle, viewModelScope)
            }
        private val editorEnvironment =
            ListsEditorEnvironment(
                repository = repository,
                state = mutableState,
                savedState = savedStateHandle,
                scope = viewModelScope,
                owned = editorRepositories?.let { OwnedListEditorAccess(it, { editorOwnerBinding?.owner }, { refresh() }) },
            )
        private val ownedEditors = editorRepositories?.let { OwnedListEditors(editorEnvironment) }
        private val pages = pagingRepositories?.let { ListsPagingController(it, workspaceRepository.selectedWorkspaceId, viewModelScope) }
        private val pageInteractions =
            pages?.let { controller ->
                editorRepositories?.let {
                    ListPagedInteractions(
                        controller,
                        it.writes,
                        viewModelScope,
                        ::onListEditorAction,
                        ::onListItemEditorAction,
                        ::onConversionAction,
                    )
                }
            }
        private val conversionController =
            ListConversionController(
                repository = repository,
                boardRepository = boardRepository,
                scope = viewModelScope,
                store = ListConversionStateStore(mutableState, conversionSavedState),
            )
        private val ownedConversionController =
            conversionRepositories?.takeIf { it.conversions != null }?.let {
                OwnedListConversionController(
                    it,
                    viewModelScope,
                    ListConversionStateStore(mutableState, conversionSavedState),
                    { pages?.refresh() },
                )
            }
        val conversionBoardActions = ownedConversionController?.boardActions
        val conversionColumnActions = ownedConversionController?.columnActions
        val state: StateFlow<ListsUiState> = mutableState.asStateFlow()
        private var refreshJob: Job? = null
        private var refreshGeneration = 0L

        init {
            pages?.let { controller ->
                viewModelScope.launch { controller.state.collect { page -> mutableState.update { it.copy(paging = page) } } }
            }
            pageInteractions?.let { interactions ->
                viewModelScope.launch {
                    interactions.state.collect { result ->
                        mutableState.update {
                            it.copy(
                                mutating = result.busy,
                                error = result.error,
                                listDeleteCompletionVersion = result.archivedListVersion,
                            )
                        }
                    }
                }
            }
            viewModelScope.launch {
                workspaceRepository.selectedWorkspaceId
                    .flatMapLatest { workspaceId ->
                        refreshGeneration++
                        refreshJob?.cancel()
                        conversionController.onWorkspaceChanged()
                        ownedConversionController?.close()
                        mutableState.update { it.forWorkspace(workspaceId, savedStateHandle) }
                        ownedEditors?.invalidate()
                        editorOwnerBinding?.restore()
                        if (pages == null) workspaceId?.let(::refresh)
                        if (workspaceId == null || pages != null) flowOf(emptyList()) else repository.lists(workspaceId)
                    }.collect { lists ->
                        mutableState.update { state ->
                            state.copy(lists = lists, loading = state.loading && lists.isEmpty())
                        }
                    }
            }
            viewModelScope.launch {
                workspaceRepository.selectedWorkspaceId
                    .flatMapLatest { workspaceId ->
                        if (workspaceId == null ||
                            ownedConversionController != null
                        ) {
                            flowOf(emptyList())
                        } else {
                            boardRepository.boards(workspaceId)
                        }
                    }.collect { boards ->
                        mutableState.update { it.copy(boards = boards) }
                        if (ownedConversionController == null) conversionController.onBoardsChanged()
                    }
            }
        }

        fun refresh(workspaceId: Int? = null) {
            pages?.let {
                it.refresh()
                return
            }
            val snapshot = mutableState.value
            val target = workspaceId ?: snapshot.workspaceId ?: return
            if (target != snapshot.workspaceId || snapshot.refreshing || snapshot.mutating) return
            val generation = ++refreshGeneration
            mutableState.update { it.copy(refreshing = true, error = null) }
            refreshJob =
                viewModelScope.launch {
                    val result = repository.refresh(target)
                    if (generation != refreshGeneration || mutableState.value.workspaceId != target) return@launch
                    mutableState.update {
                        it.copy(
                            loading = false,
                            refreshing = false,
                            error = (result as? Outcome.Failure)?.error,
                        )
                    }
                }
        }

        fun setQuery(value: String) {
            mutableState.update { it.copy(query = value) }
            pages?.filter(mutableState.value)
        }

        fun toggleCompletedFilter() {
            mutableState.update { it.copy(showCompleted = !it.showCompleted) }
            pages?.filter(mutableState.value)
        }

        fun setGrouping(value: ListGrouping) {
            mutableState.update { it.copy(grouping = value) }
            pages?.filter(mutableState.value)
        }

        val pagedAction: (ListPagedAction) -> Unit = { pageInteractions?.action(it) }

        fun onListEditorAction(action: ListEditorAction) {
            ownedEditors?.let {
                it.list(action)
                return
            }
            handleListEditorAction(
                action = action,
                workspaceId = mutableState.value.workspaceId,
                environment = editorEnvironment,
            )
        }

        fun onListItemEditorAction(action: ListItemEditorAction) {
            ownedEditors?.let {
                it.item(action)
                return
            }
            handleListItemEditorAction(
                action = action,
                workspaceId = mutableState.value.workspaceId,
                environment = editorEnvironment,
            )
        }

        fun archiveList(listId: Int) {
            val workspaceId = mutableState.value.workspaceId ?: return
            mutate(completion = MutationCompletion.LIST_DELETE) { repository.archiveList(workspaceId, listId) }
        }

        fun toggleItem(
            listId: Int,
            itemId: Int,
        ) {
            val workspaceId = mutableState.value.workspaceId ?: return
            mutate { repository.toggleItem(workspaceId, listId, itemId) }
        }

        fun archiveItem(
            listId: Int,
            itemId: Int,
        ) {
            val workspaceId = mutableState.value.workspaceId ?: return
            mutate { repository.archiveItem(workspaceId, listId, itemId) }
        }

        fun moveItem(
            listId: Int,
            itemId: Int,
            delta: Int,
        ) {
            val workspaceId = mutableState.value.workspaceId ?: return
            val items =
                mutableState.value.lists
                    .firstOrNull { it.id == listId }
                    ?.items
                    ?.sortedBy { it.sortOrder }
                    .orEmpty()
            val source = items.indexOfFirst { it.id == itemId }
            if (source < 0) return
            val destination = (source + delta).coerceIn(items.indices)
            if (source == destination) return
            val ordered = items.map { it.id }.toMutableList().apply { add(destination, removeAt(source)) }
            mutate { repository.reorderItems(workspaceId, listId, ordered) }
        }

        fun onConversionAction(action: ListConversionAction) {
            ownedConversionController?.let {
                it.action(action)
                return
            }
            conversionController.onAction(action)
        }

        fun clearError() {
            pageInteractions?.clearError()
            mutableState.update {
                it.copy(
                    error = null,
                    listEditor = it.listEditor?.copy(failure = null),
                    itemEditor = it.itemEditor?.copy(failure = null),
                )
            }
        }

        private fun mutate(
            loading: Boolean = false,
            completion: MutationCompletion = MutationCompletion.NONE,
            block: suspend () -> Outcome<*>,
        ) {
            viewModelScope.launch {
                mutableState.update { it.copy(loading = loading || it.loading, mutating = !loading, error = null) }
                when (val result = block()) {
                    is Outcome.Success -> mutableState.update { it.completed(completion) }
                    is Outcome.Failure -> mutableState.update { it.copy(loading = false, mutating = false, error = result.error) }
                }
            }
        }
    }

private fun ListsPagingController.filter(state: ListsUiState) = filter(state.query, state.showCompleted, state.grouping)

private enum class MutationCompletion {
    NONE,
    CONVERSION,
    LIST_DELETE,
}

private fun ListsUiState.completed(completion: MutationCompletion): ListsUiState =
    copy(
        loading = false,
        mutating = false,
        error = null,
        conversionCompletionVersion = conversionCompletionVersion + completion.incrementFor(MutationCompletion.CONVERSION),
        listDeleteCompletionVersion = listDeleteCompletionVersion + completion.incrementFor(MutationCompletion.LIST_DELETE),
    )

private fun MutationCompletion.incrementFor(expected: MutationCompletion): Long = if (this == expected) 1 else 0

private fun ListsUiState.forWorkspace(
    workspaceId: Int?,
    savedState: SavedStateHandle,
): ListsUiState =
    copy(
        workspaceId = workspaceId,
        lists = emptyList(),
        boards = emptyList(),
        loading = workspaceId != null,
        refreshing = false,
        mutating = false,
        error = null,
        listEditor = retainListEditorForWorkspace(listEditor, workspaceId, savedState),
        itemEditor = retainItemEditorForWorkspace(itemEditor, workspaceId, savedState),
        conversionEditor = conversionEditor?.takeIf { it.workspaceId == workspaceId },
    )
