package com.johnsontech.kanbantasker.feature.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardReadRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoicePaging
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
@Suppress("TooManyFunctions")
class MyPlateViewModel
    @Inject
    constructor(
        private val repository: AgendaRepository,
        private val workspaces: WorkspaceRepository,
        boardRepository: BoardRepository,
        groupedRepository: GroupedAgendaRepository? = null,
        workspaceCatalog: WorkspaceCatalogRepository? = null,
        boardCatalog: BoardCatalogRepository? = null,
    ) : ViewModel() {
        private val boardReadRepository: BoardReadRepository = boardRepository
        private val mutableState = MutableStateFlow(MyPlateUiState(workspaceChoices = workspaceCatalog?.let { WorkspaceChoiceState() }))
        private val workspaceChoices = workspaceCatalog?.let { WorkspaceChoicePaging(it, viewModelScope) }
        private val groupedLoader = groupedRepository?.let { MyPlateGroupedLoader(it, viewModelScope, mutableState) }
        private val boardPager = groupedRepository?.let { MyPlateBoardPager(it, viewModelScope, mutableState) }
        val windowActions = MyPlateWindowActions(mutableState, groupedLoader, boardPager)
        private val agendaGeneration = GenerationGuard()
        private val quickTaskGeneration = GenerationGuard()
        private val workspaceSelectionGeneration = GenerationGuard()
        private var refreshJob: Job? = null
        private var quickTaskJob: Job? = null
        private var workspaceSelectionJob: Job? = null
        private var openSingleBoardDirectly = false
        private val quickBoardChoices =
            boardCatalog?.let { catalog ->
                AgendaQuickTaskBoardChoices(
                    catalog,
                    viewModelScope,
                    selected = { workspace, board -> publishNavigation(MyPlateNavigationIntent.OpenTaskEditor(workspace, board.id)) },
                    empty = { workspace -> publishBoardRequirement(workspace, "Create a board before adding a task.") },
                )
            }
        val state: StateFlow<MyPlateUiState> = mutableState.asStateFlow()

        init {
            quickBoardChoices?.let { choices ->
                viewModelScope.launch {
                    choices.state.collect { value ->
                        mutableState.update {
                            if (value.picker != AgendaQuickTaskPicker.NONE || it.quickTask.picker == AgendaQuickTaskPicker.BOARD) {
                                it.copy(quickTask = value)
                            } else {
                                it
                            }
                        }
                    }
                }
            }
            workspaceChoices?.let { choices ->
                viewModelScope.launch { choices.state.collect { value -> mutableState.update { it.copy(workspaceChoices = value) } } }
            }
            observeWorkspaces()
            observeSelectedWorkspace()
        }

        fun setQuery(value: String) {
            mutableState.update { it.copy(query = value, expandedGroups = emptySet()) }
            if (mutableState.value.agenda == null) groupedLoader?.load(debounce = true)
        }

        fun setGrouping(value: MyPlateGrouping) {
            mutableState.update { it.copy(grouping = value, expandedGroups = emptySet()) }
            if (mutableState.value.agenda == null) groupedLoader?.load()
        }

        fun toggleGroup(identity: MyPlateGroupIdentity) {
            mutableState.update { current ->
                val expanded = current.expandedGroups.toMutableSet()
                if (!expanded.add(identity)) expanded.remove(identity)
                current.copy(expandedGroups = expanded)
            }
            if (identity in mutableState.value.expandedGroups) groupedLoader?.loadMoreTasks(identity)
        }

        fun loadMoreGroups() {
            groupedLoader?.loadMoreGroups()
        }

        fun loadMoreGroupTasks(identity: MyPlateGroupIdentity) {
            groupedLoader?.loadMoreTasks(identity)
        }

        fun searchBoardOptions(value: String) {
            boardPager?.search(value, debounce = true)
        }

        fun loadMoreBoardOptions() {
            boardPager?.more()
        }

        fun retryBoardOptions() {
            boardPager?.retry()
        }

        fun refresh() {
            requestRefresh(mutableState.value.selectedWorkspaceId, retainContent = true)
        }

        fun dismissError() {
            mutableState.update { it.copy(error = null, failedWorkspaceSelectionId = null) }
        }

        fun requestQuickTask() {
            dismissError()
            if (mutableState.value.scope == MyPlateWorkspaceScope.ALL) {
                requestQuickTaskFromAllWorkspaces()
            } else {
                requestQuickTaskFromCurrentWorkspace()
            }
        }

        fun selectQuickTaskWorkspace(workspaceId: Int) {
            val workspace =
                (mutableState.value.workspaceChoices?.items ?: mutableState.value.workspaces)
                    .firstOrNull { it.id == workspaceId } ?: return
            loadQuickTaskBoards(workspace.id, workspace.name, directWhenSingle = false)
        }

        fun selectQuickTaskBoard(boardId: Int) {
            if (quickBoardChoices != null) {
                quickBoardChoices.select(boardId)
                return
            }
            val quickTask = mutableState.value.quickTask
            val workspaceId = quickTask.workspaceId ?: return
            val board = quickTask.boards.firstOrNull { it.id == boardId } ?: return
            mutableState.update { it.copy(quickTask = AgendaQuickTaskState()) }
            publishNavigation(MyPlateNavigationIntent.OpenTaskEditor(workspaceId, board.id))
        }

        fun retryQuickTaskBoards() {
            val quickTask = mutableState.value.quickTask
            val workspaceId = quickTask.workspaceId ?: return
            loadQuickTaskBoards(
                workspaceId = workspaceId,
                workspaceName = quickTask.workspaceName.orEmpty(),
                directWhenSingle = openSingleBoardDirectly,
            )
        }

        fun searchQuickTaskBoards(query: String) = quickBoardChoices?.search(query)

        fun loadMoreQuickTaskBoards() = quickBoardChoices?.loadMore()

        fun loadEarlierQuickTaskBoards() = quickBoardChoices?.loadEarlier()

        fun observeQuickTaskBoards(viewport: com.johnsontech.kanbantasker.core.ui.BoardChoiceViewport) =
            quickBoardChoices?.observe(viewport)

        fun retryQuickTaskBoardChoices() = quickBoardChoices?.retry()

        fun dismissQuickTask() {
            cancelQuickTaskSelection()
        }

        fun confirmOpenBoards() {
            val requirement = mutableState.value.boardRequirement ?: return
            mutableState.update { it.copy(boardRequirement = null) }
            publishNavigation(
                MyPlateNavigationIntent.OpenBoards(
                    workspaceId = requirement.workspaceId,
                    message = requirement.message,
                ),
            )
        }

        fun dismissBoardRequirement() {
            mutableState.update { it.copy(boardRequirement = null) }
        }

        fun consumeNavigation() {
            mutableState.update { it.copy(navigationIntent = null) }
        }

        fun openWorkspaceSelector() {
            cancelQuickTaskSelection()
            workspaceChoices?.open()
            mutableState.update {
                it.copy(workspaceSelectorVisible = true, failedWorkspaceSelectionId = null, error = null)
            }
        }

        fun dismissWorkspaceSelector() {
            if (mutableState.value.selectingWorkspace) return
            workspaceChoices?.close()
            mutableState.update {
                it.copy(workspaceSelectorVisible = false, failedWorkspaceSelectionId = null, error = null)
            }
        }

        fun selectAllWorkspaces() {
            workspaceChoices?.close()
            cancelQuickTaskSelection()
            cancelWorkspaceSelection()
            val workspaceId = mutableState.value.selectedWorkspaceId
            mutableState.update {
                it.copy(
                    scope = MyPlateWorkspaceScope.ALL,
                    workspaceSelectorVisible = false,
                    selectingWorkspace = false,
                    failedWorkspaceSelectionId = null,
                    expandedGroups = emptySet(),
                    filters = it.filters.copy(board = null),
                    filterDraft = null,
                    error = null,
                )
            }
            requestRefresh(workspaceId, retainContent = false)
        }

        fun selectWorkspace(workspaceId: Int) {
            val workspace =
                (mutableState.value.workspaceChoices?.items ?: mutableState.value.workspaces)
                    .firstOrNull { it.id == workspaceId } ?: return
            cancelQuickTaskSelection()
            val previousScope = mutableState.value.scope
            val previousWorkspaceId = mutableState.value.selectedWorkspaceId
            mutableState.update {
                it.copy(
                    scope = MyPlateWorkspaceScope.CURRENT,
                    selectingWorkspace = true,
                    failedWorkspaceSelectionId = null,
                    error = null,
                )
            }
            val selectionToken = workspaceSelectionGeneration.advance()
            workspaceSelectionJob?.cancel()
            workspaceSelectionJob =
                viewModelScope.launch {
                    when (val result = workspaces.select(workspace.id)) {
                        is Outcome.Success ->
                            if (workspaceSelectionGeneration.owns(selectionToken)) {
                                completeWorkspaceSelection(workspace.id, previousWorkspaceId, previousScope)
                            }
                        is Outcome.Failure ->
                            if (workspaceSelectionGeneration.owns(selectionToken)) {
                                mutableState.update {
                                    it.copy(
                                        scope = previousScope,
                                        selectingWorkspace = false,
                                        failedWorkspaceSelectionId = workspace.id,
                                        error = result.error,
                                    )
                                }
                            }
                    }
                }
        }

        fun retryWorkspaceSelection() {
            mutableState.value.failedWorkspaceSelectionId?.let(::selectWorkspace)
        }

        fun searchWorkspaceChoices(query: String) = workspaceChoices?.search(query)

        fun loadMoreWorkspaceChoices() = workspaceChoices?.loadMore()

        fun retryWorkspaceChoices() = workspaceChoices?.retry()

        fun workspaceChoiceActions() =
            workspaceChoices?.actions() ?: com.johnsontech.kanbantasker.core.ui
                .WorkspaceChoiceActions()

        fun openFilters() {
            mutableState.update { it.copy(filterDraft = it.filters, error = null) }
            if (mutableState.value.pagedContent != null) boardPager?.search("")
        }

        fun dismissFilters() {
            mutableState.update { it.copy(filterDraft = null, boardPage = it.boardPage.copy(draftSelected = null)) }
        }

        fun setDraftBoard(value: MyPlateBoardIdentity?) {
            updateFilterDraft { copy(board = value) }
            mutableState.update {
                it.copy(
                    boardPage =
                        it.boardPage.copy(
                            draftSelected =
                                it.boardPage.options.firstOrNull { option ->
                                    option.identity ==
                                        value
                                },
                        ),
                )
            }
        }

        fun setDraftPriority(value: MyPlatePriorityFilter) {
            updateFilterDraft { copy(priority = value) }
        }

        fun setDraftIncludeArchived(value: Boolean) {
            updateFilterDraft { copy(includeArchived = value) }
        }

        fun resetDraftFilters() {
            mutableState.update { it.copy(filterDraft = MyPlateFilters(), boardPage = it.boardPage.copy(draftSelected = null)) }
        }

        fun applyFilters() {
            val draft = mutableState.value.filterDraft ?: return
            val archiveChanged = draft.includeArchived != mutableState.value.filters.includeArchived
            mutableState.update {
                it.copy(
                    filters = draft,
                    boardPage =
                        it.boardPage.copy(
                            selected =
                                it.boardPage.options.firstOrNull { option ->
                                    option.identity == draft.board
                                },
                            draftSelected = null,
                        ),
                    filterDraft = null,
                    expandedGroups = emptySet(),
                    error = null,
                )
            }
            if (archiveChanged ||
                mutableState.value.pagedContent != null
            ) {
                requestRefresh(mutableState.value.selectedWorkspaceId, retainContent = true)
            }
        }

        fun removeBoardFilter() {
            updateAppliedFilters { copy(board = null) }
        }

        fun removePriorityFilter() {
            updateAppliedFilters { copy(priority = MyPlatePriorityFilter.ANY) }
        }

        fun removeArchivedFilter() {
            if (!mutableState.value.filters.includeArchived) return
            updateAppliedFilters { copy(includeArchived = false) }
            if (mutableState.value.agenda != null) requestRefresh(mutableState.value.selectedWorkspaceId, retainContent = true)
        }

        private fun observeWorkspaces() {
            viewModelScope.launch {
                workspaces.workspaces.collect { values ->
                    mutableState.update { current ->
                        current.copy(workspaces = values.filter { it.archivedAt == null })
                    }
                }
            }
        }

        private fun observeSelectedWorkspace() {
            viewModelScope.launch {
                workspaces.selectedWorkspaceId.collect { workspaceId ->
                    val previousWorkspaceId = mutableState.value.selectedWorkspaceId
                    mutableState.update { current ->
                        val workspaceChanged = workspaceId != previousWorkspaceId
                        current.copy(
                            selectedWorkspaceId = workspaceId,
                            filters =
                                if (workspaceChanged && current.scope == MyPlateWorkspaceScope.CURRENT) {
                                    current.filters.copy(board = null)
                                } else {
                                    current.filters
                                },
                            filterDraft = null,
                            expandedGroups = if (workspaceChanged) emptySet() else current.expandedGroups,
                        )
                    }
                    requestRefresh(workspaceId, retainContent = workspaceId == previousWorkspaceId)
                }
            }
        }

        private fun completeWorkspaceSelection(
            workspaceId: Int,
            previousWorkspaceId: Int?,
            previousScope: MyPlateWorkspaceScope,
        ) {
            workspaceChoices?.close()
            mutableState.update {
                it.copy(
                    workspaceSelectorVisible = false,
                    selectingWorkspace = false,
                    failedWorkspaceSelectionId = null,
                    filters = it.filters.copy(board = null),
                    filterDraft = null,
                    expandedGroups = emptySet(),
                    error = null,
                )
            }
            if (workspaceId == previousWorkspaceId) {
                requestRefresh(workspaceId, retainContent = previousScope == MyPlateWorkspaceScope.CURRENT)
            }
        }

        private fun requestRefresh(
            workspaceId: Int?,
            retainContent: Boolean,
        ) {
            if (groupedLoader != null && workspaceId != null) {
                val previous = mutableState.value.pagedContent?.query
                val current = mutableState.value
                if (previous?.workspaceId != workspaceId || previous?.scope?.name != current.scope.name) boardPager?.clear()
                groupedLoader.load()
                return
            }
            groupedLoader?.clear()
            boardPager?.clear()
            val requestGeneration = agendaGeneration.advance()
            val scope = mutableState.value.scope
            val includeArchived = mutableState.value.filters.includeArchived
            refreshJob?.cancel()
            refreshJob =
                viewModelScope.launch {
                    loadAgenda(workspaceId, scope, includeArchived, requestGeneration, retainContent)
                }
        }

        private suspend fun loadAgenda(
            workspaceId: Int?,
            scope: MyPlateWorkspaceScope,
            includeArchived: Boolean,
            requestGeneration: Long,
            retainContent: Boolean,
        ) {
            if (workspaceId == null) {
                publishNoWorkspace(requestGeneration)
                return
            }
            if (!agendaGeneration.owns(requestGeneration)) return
            startAgendaLoad(retainContent)
            val result =
                repository.myPlate(
                    AgendaQuery(
                        scope = if (scope == MyPlateWorkspaceScope.ALL) AgendaScope.ALL else AgendaScope.CURRENT,
                        workspaceId = workspaceId,
                        includeArchived = includeArchived,
                    ),
                )
            if (!agendaGeneration.owns(requestGeneration)) return
            mutableState.update { current ->
                when (result) {
                    is Outcome.Success ->
                        current.copy(
                            agenda = result.value,
                            loading = false,
                            refreshing = false,
                            error = null,
                        )
                    is Outcome.Failure ->
                        current.copy(
                            loading = false,
                            refreshing = false,
                            error = result.error,
                        )
                }
            }
        }

        private fun startAgendaLoad(retainContent: Boolean) {
            mutableState.update { current ->
                val keepContent = retainContent && current.agenda != null
                current.copy(
                    agenda = current.agenda.takeIf { keepContent },
                    loading = !keepContent,
                    refreshing = keepContent,
                    error = null,
                )
            }
        }

        private fun publishNoWorkspace(requestGeneration: Long) {
            if (!agendaGeneration.owns(requestGeneration)) return
            mutableState.update {
                it.copy(
                    agenda = null,
                    loading = false,
                    refreshing = false,
                    error = null,
                )
            }
        }

        private fun updateFilterDraft(transform: MyPlateFilters.() -> MyPlateFilters) {
            mutableState.update { current ->
                current.copy(filterDraft = current.filterDraft?.transform())
            }
        }

        private fun updateAppliedFilters(transform: MyPlateFilters.() -> MyPlateFilters) {
            mutableState.update { current ->
                current.copy(
                    filters = current.filters.transform(),
                    expandedGroups = emptySet(),
                    error = null,
                )
            }
            if (mutableState.value.pagedContent != null) groupedLoader?.load()
        }

        private fun requestQuickTaskFromAllWorkspaces() {
            quickTaskGeneration.advance()
            quickTaskJob?.cancel()
            val availableWorkspaces = mutableState.value.workspaces
            if (workspaceChoices == null && availableWorkspaces.isEmpty()) {
                publishBoardRequirement(null, "Create a workspace and board before adding a task.")
                return
            }
            workspaceChoices?.open()
            mutableState.update {
                it.copy(
                    workspaceSelectorVisible = false,
                    quickTask = AgendaQuickTaskState(picker = AgendaQuickTaskPicker.WORKSPACE),
                    boardRequirement = null,
                )
            }
        }

        private fun requestQuickTaskFromCurrentWorkspace() {
            val workspaceId = mutableState.value.selectedWorkspaceId
            val workspace = mutableState.value.selectedWorkspace
            if (workspaceId == null) {
                publishBoardRequirement(null, "Create a workspace and board before adding a task.")
                return
            }
            loadQuickTaskBoards(workspaceId, workspace?.name.orEmpty(), directWhenSingle = true)
        }

        private fun loadQuickTaskBoards(
            workspaceId: Int,
            workspaceName: String,
            directWhenSingle: Boolean,
        ) {
            workspaceChoices?.close()
            val requestGeneration = quickTaskGeneration.advance()
            quickTaskJob?.cancel()
            openSingleBoardDirectly = directWhenSingle
            if (quickBoardChoices != null) {
                mutableState.update { it.copy(workspaceSelectorVisible = false, boardRequirement = null) }
                quickBoardChoices.open(workspaceId, workspaceName, directWhenSingle)
                return
            }
            mutableState.update {
                it.copy(
                    workspaceSelectorVisible = false,
                    quickTask =
                        AgendaQuickTaskState(
                            picker = AgendaQuickTaskPicker.BOARD,
                            loading = true,
                            workspaceId = workspaceId,
                            workspaceName = workspaceName,
                        ),
                    boardRequirement = null,
                )
            }
            quickTaskJob =
                viewModelScope.launch {
                    val result = boardReadRepository.refresh(workspaceId)
                    if (!quickTaskGeneration.owns(requestGeneration)) return@launch
                    publishQuickTaskBoards(workspaceId, workspaceName, result, directWhenSingle)
                }
        }

        private fun publishQuickTaskBoards(
            workspaceId: Int,
            workspaceName: String,
            result: Outcome<List<Board>>,
            directWhenSingle: Boolean,
        ) {
            when (result) {
                is Outcome.Success -> resolveQuickTaskBoards(workspaceId, workspaceName, result.value, directWhenSingle)
                is Outcome.Failure ->
                    mutableState.update {
                        it.copy(
                            quickTask =
                                it.quickTask.copy(
                                    loading = false,
                                    boards = emptyList(),
                                    failure = result.error,
                                ),
                        )
                    }
            }
        }

        private fun resolveQuickTaskBoards(
            workspaceId: Int,
            workspaceName: String,
            boards: List<Board>,
            directWhenSingle: Boolean,
        ) {
            when (val resolution = AgendaQuickTaskPolicy.resolve(boards, directWhenSingle)) {
                AgendaQuickTaskResolution.BoardRequired ->
                    publishBoardRequirement(
                        workspaceId,
                        "A board is required before you can create a task" + quickTaskWorkspaceSuffix(workspaceName) + ".",
                    )
                is AgendaQuickTaskResolution.OpenEditor -> {
                    mutableState.update { it.copy(quickTask = AgendaQuickTaskState()) }
                    publishNavigation(MyPlateNavigationIntent.OpenTaskEditor(workspaceId, resolution.board.id))
                }
                is AgendaQuickTaskResolution.ChooseBoard ->
                    mutableState.update {
                        it.copy(
                            quickTask =
                                AgendaQuickTaskState(
                                    picker = AgendaQuickTaskPicker.BOARD,
                                    workspaceId = workspaceId,
                                    workspaceName = workspaceName,
                                    boards = resolution.boards,
                                ),
                        )
                    }
            }
        }

        private fun publishBoardRequirement(
            workspaceId: Int?,
            message: String,
        ) {
            mutableState.update {
                it.copy(
                    quickTask = AgendaQuickTaskState(),
                    boardRequirement = AgendaBoardRequirement(workspaceId, message),
                )
            }
        }

        private fun publishNavigation(intent: MyPlateNavigationIntent) {
            mutableState.update { it.copy(navigationIntent = intent) }
        }

        private fun cancelQuickTaskSelection() {
            workspaceChoices?.close()
            quickBoardChoices?.close()
            quickTaskGeneration.advance()
            quickTaskJob?.cancel()
            mutableState.update { it.copy(quickTask = AgendaQuickTaskState(), boardRequirement = null) }
        }

        private fun cancelWorkspaceSelection() {
            workspaceSelectionGeneration.advance()
            workspaceSelectionJob?.cancel()
            workspaceSelectionJob = null
        }
    }

private fun quickTaskWorkspaceSuffix(workspaceName: String): String = workspaceName.takeIf(String::isNotBlank)?.let { " in $it" }.orEmpty()
