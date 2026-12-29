package com.johnsontech.kanbantasker.feature.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardReadRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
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
class TodayViewModel
    @Inject
    constructor(
        private val agendaRepository: AgendaRepository,
        private val workspaceRepository: WorkspaceRepository,
        boardRepository: BoardRepository,
        todayPageRepository: TodayPageRepository? = null,
        workspaceCatalog: WorkspaceCatalogRepository? = null,
        boardCatalog: BoardCatalogRepository? = null,
    ) : ViewModel() {
        private val boardReadRepository: BoardReadRepository = boardRepository
        private val mutableState = MutableStateFlow(TodayUiState(workspaceChoices = workspaceCatalog?.let { WorkspaceChoiceState() }))
        private val workspaceChoices = workspaceCatalog?.let { WorkspaceChoicePaging(it, viewModelScope) }
        private val pagedLoader = todayPageRepository?.let { TodayPagedLoader(it, viewModelScope, mutableState) }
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
                    selected = { workspace, board -> publishNavigation(TodayNavigationIntent.OpenTaskEditor(workspace, board.id)) },
                    empty = { workspace -> publishBoardRequirement(workspace, "Create a board before adding a task.") },
                )
            }
        val state: StateFlow<TodayUiState> = mutableState.asStateFlow()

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

        fun refresh() {
            requestRefresh(mutableState.value.selectedWorkspaceId, retainContent = true)
        }

        /** Revalidates stale-while-visible data once when the Today route becomes active. */
        fun onActivated() {
            val current = mutableState.value
            if (current.loading || current.refreshing) return
            requestRefresh(current.selectedWorkspaceId, retainContent = true)
        }

        fun toggleScope() {
            if (mutableState.value.scope == TodayWorkspaceScope.ALL) {
                selectCurrentScope()
            } else {
                selectAllWorkspaces()
            }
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
                    scope = TodayWorkspaceScope.ALL,
                    workspaceSelectorVisible = false,
                    selectingWorkspace = false,
                    failedWorkspaceSelectionId = null,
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
                    scope = TodayWorkspaceScope.CURRENT,
                    selectingWorkspace = true,
                    failedWorkspaceSelectionId = null,
                    error = null,
                )
            }
            val selectionToken = workspaceSelectionGeneration.advance()
            workspaceSelectionJob?.cancel()
            workspaceSelectionJob =
                viewModelScope.launch {
                    when (val result = workspaceRepository.select(workspace.id)) {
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
            val workspaceId = mutableState.value.failedWorkspaceSelectionId ?: return
            selectWorkspace(workspaceId)
        }

        fun searchWorkspaceChoices(query: String) = workspaceChoices?.search(query)

        fun loadMoreWorkspaceChoices() = workspaceChoices?.loadMore()

        fun retryWorkspaceChoices() = workspaceChoices?.retry()

        fun workspaceChoiceActions() =
            workspaceChoices?.actions() ?: com.johnsontech.kanbantasker.core.ui
                .WorkspaceChoiceActions()

        fun setFocus(focus: TodayFocus) {
            mutableState.update { it.copy(focus = focus, expandedSections = emptySet()) }
        }

        fun toggleSection(kind: TodaySectionKind) {
            mutableState.update { current ->
                val expanded = current.expandedSections.toMutableSet()
                if (!expanded.add(kind)) expanded.remove(kind)
                current.copy(expandedSections = expanded)
            }
            if (kind in mutableState.value.expandedSections) pagedLoader?.next(kind)
        }

        fun loadMore(kind: TodaySectionKind) {
            pagedLoader?.next(kind)
        }

        fun loadPrevious(kind: TodaySectionKind) {
            pagedLoader?.next(kind, preceding = true)
        }

        fun rememberViewport(
            kind: TodaySectionKind,
            taskId: Int,
            offset: Int,
        ) {
            pagedLoader?.rememberViewport(kind, taskId, offset)
        }

        fun dismissError() {
            mutableState.update { it.copy(error = null, failedWorkspaceSelectionId = null) }
        }

        fun requestKora() {
            publishNavigation(TodayNavigationIntent.OpenKora)
        }

        fun requestQuickTask() {
            dismissError()
            if (mutableState.value.scope == TodayWorkspaceScope.ALL) {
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
            mutableState.update { it.copy(quickTask = TodayQuickTaskState()) }
            publishNavigation(TodayNavigationIntent.OpenTaskEditor(workspaceId, board.id))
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
                TodayNavigationIntent.OpenBoards(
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

        private fun observeWorkspaces() {
            viewModelScope.launch {
                workspaceRepository.workspaces.collect { values ->
                    mutableState.update { current ->
                        current.copy(workspaces = values.filter { it.archivedAt == null })
                    }
                }
            }
        }

        private fun observeSelectedWorkspace() {
            viewModelScope.launch {
                workspaceRepository.selectedWorkspaceId.collect { workspaceId ->
                    val previousWorkspaceId = mutableState.value.selectedWorkspaceId
                    mutableState.update { it.copy(selectedWorkspaceId = workspaceId) }
                    requestRefresh(workspaceId, retainContent = workspaceId == previousWorkspaceId)
                }
            }
        }

        private fun selectCurrentScope() {
            cancelQuickTaskSelection()
            cancelWorkspaceSelection()
            val workspaceId = mutableState.value.selectedWorkspaceId
            mutableState.update {
                it.copy(
                    scope = TodayWorkspaceScope.CURRENT,
                    workspaceSelectorVisible = false,
                    selectingWorkspace = false,
                    failedWorkspaceSelectionId = null,
                    error = null,
                )
            }
            requestRefresh(workspaceId, retainContent = false)
        }

        private fun completeWorkspaceSelection(
            workspaceId: Int,
            previousWorkspaceId: Int?,
            previousScope: TodayWorkspaceScope,
        ) {
            workspaceChoices?.close()
            mutableState.update {
                it.copy(
                    workspaceSelectorVisible = false,
                    selectingWorkspace = false,
                    failedWorkspaceSelectionId = null,
                    error = null,
                )
            }
            if (workspaceId == previousWorkspaceId) {
                requestRefresh(workspaceId, retainContent = previousScope == TodayWorkspaceScope.CURRENT)
            }
        }

        private fun requestRefresh(
            workspaceId: Int?,
            retainContent: Boolean,
        ) {
            if (pagedLoader != null) {
                pagedLoader.load(retainContent)
                return
            }
            val requestGeneration = agendaGeneration.advance()
            val scope = mutableState.value.scope
            refreshJob?.cancel()
            refreshJob =
                viewModelScope.launch {
                    loadAgenda(workspaceId, scope, requestGeneration, retainContent)
                }
        }

        private suspend fun loadAgenda(
            workspaceId: Int?,
            scope: TodayWorkspaceScope,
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
                agendaRepository.today(
                    AgendaQuery(
                        scope = if (scope == TodayWorkspaceScope.ALL) AgendaScope.ALL else AgendaScope.CURRENT,
                        workspaceId = workspaceId,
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

        private fun requestQuickTaskFromAllWorkspaces() {
            quickTaskGeneration.advance()
            quickTaskJob?.cancel()
            val workspaces = mutableState.value.workspaces
            if (workspaceChoices == null && workspaces.isEmpty()) {
                publishBoardRequirement(null, "Create a workspace and board before adding a task.")
                return
            }
            workspaceChoices?.open()
            mutableState.update {
                it.copy(
                    workspaceSelectorVisible = false,
                    quickTask = TodayQuickTaskState(picker = TodayQuickTaskPicker.WORKSPACE),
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
                        TodayQuickTaskState(
                            picker = TodayQuickTaskPicker.BOARD,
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
            when (val resolution = TodayQuickTaskPolicy.resolve(boards, directWhenSingle)) {
                TodayQuickTaskResolution.BoardRequired ->
                    publishBoardRequirement(
                        workspaceId,
                        "A board is required before you can create a task" + workspaceSuffix(workspaceName) + ".",
                    )
                is TodayQuickTaskResolution.OpenEditor -> {
                    mutableState.update { it.copy(quickTask = TodayQuickTaskState()) }
                    publishNavigation(TodayNavigationIntent.OpenTaskEditor(workspaceId, resolution.board.id))
                }
                is TodayQuickTaskResolution.ChooseBoard ->
                    mutableState.update {
                        it.copy(
                            quickTask =
                                TodayQuickTaskState(
                                    picker = TodayQuickTaskPicker.BOARD,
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
                    quickTask = TodayQuickTaskState(),
                    boardRequirement = TodayBoardRequirement(workspaceId, message),
                )
            }
        }

        private fun publishNavigation(intent: TodayNavigationIntent) {
            mutableState.update { it.copy(navigationIntent = intent) }
        }

        private fun cancelQuickTaskSelection() {
            workspaceChoices?.close()
            quickBoardChoices?.close()
            quickTaskGeneration.advance()
            quickTaskJob?.cancel()
            mutableState.update { it.copy(quickTask = TodayQuickTaskState(), boardRequirement = null) }
        }

        private fun cancelWorkspaceSelection() {
            workspaceSelectionGeneration.advance()
            workspaceSelectionJob?.cancel()
            workspaceSelectionJob = null
        }
    }

private fun workspaceSuffix(workspaceName: String): String = workspaceName.takeIf(String::isNotBlank)?.let { " in $it" }.orEmpty()
