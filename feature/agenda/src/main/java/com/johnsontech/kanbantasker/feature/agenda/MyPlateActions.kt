package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Actual route callbacks share the ViewModel's private owned windows, not a second lifetime. */
class MyPlateWindowActions internal constructor(
    private val state: MutableStateFlow<MyPlateUiState>,
    private val loader: MyPlateGroupedLoader?,
    private val boards: MyPlateBoardPager?,
) {
    fun rememberViewport(viewport: MyPlateViewport) = loader?.rememberViewport(viewport)

    fun continueWindow(request: MyPlateContinuation) {
        val current = state.value
        if (!request.matches(current)) return
        if (request.groupKey != null && MyPlateGroupIdentity(current.grouping, request.groupKey) !in current.expandedGroups) return
        if (request.groupKey == null) {
            loader?.loadMoreGroups(request.preceding)
        } else {
            loader?.loadMoreTasks(MyPlateGroupIdentity(current.grouping, request.groupKey), request.preceding)
        }
    }

    fun admitTask(
        key: String,
        taskId: Int,
        token: Long,
    ): Boolean = state.value.readerGeneration == token && loader?.pinTask(key, taskId) == true

    fun resume() {
        state.update { it.copy(pagedContent = it.pagedContent?.copy(taskPin = null)) }
    }

    fun previousBoards() = boards?.more(preceding = true)

    fun rememberBoards(
        ids: List<Int>,
        offset: Int,
        token: Long,
    ) = boards?.viewport(ids, offset, token)

    fun continueBoards(
        token: Long,
        preceding: Boolean,
        first: Int?,
        last: Int?,
    ) {
        val page = state.value.boardPage
        val currentFirst =
            page.items
                .firstOrNull()
                ?.identity
                ?.boardId
        val currentLast =
            page.items
                .lastOrNull()
                ?.identity
                ?.boardId
        if (token != page.readerGeneration ||
            first != currentFirst ||
            last != currentLast
        ) {
            return
        }
        boards?.more(preceding)
    }
}

data class MyPlateWorkspaceActions(
    val openSelector: () -> Unit,
    val dismissSelector: () -> Unit,
    val selectAll: () -> Unit,
    val selectWorkspace: (Int) -> Unit,
    val retrySelection: () -> Unit,
    val choices: WorkspaceChoiceActions = WorkspaceChoiceActions(),
)

data class MyPlateFilterActions(
    val open: () -> Unit,
    val dismiss: () -> Unit,
    val setDraftBoard: (MyPlateBoardIdentity?) -> Unit,
    val setDraftPriority: (MyPlatePriorityFilter) -> Unit,
    val setDraftIncludeArchived: (Boolean) -> Unit,
    val resetDraft: () -> Unit,
    val apply: () -> Unit,
    val removeBoard: () -> Unit,
    val removePriority: () -> Unit,
    val removeArchived: () -> Unit,
    val searchBoards: (String) -> Unit = {},
    val moreBoards: () -> Unit = {},
    val retryBoards: () -> Unit = {},
    val previousBoards: () -> Unit = {},
    val rememberBoards: (List<Int>, Int, Long) -> Unit = { _, _, _ -> },
    val continueBoards: (Long, Boolean, Int?, Int?) -> Unit = { _, _, _, _ -> },
)

data class MyPlateNavigationActions(
    val openKora: () -> Unit,
    val openTask: (MyPlateTaskTarget) -> Unit,
    val navigate: (MyPlateNavigationIntent) -> Unit,
    val consume: () -> Unit,
)

data class MyPlateActions(
    val setQuery: (String) -> Unit,
    val setGrouping: (MyPlateGrouping) -> Unit,
    val toggleGroup: (MyPlateGroupIdentity) -> Unit,
    val refresh: () -> Unit,
    val dismissError: () -> Unit,
    val workspace: MyPlateWorkspaceActions,
    val filters: MyPlateFilterActions,
    val quickTask: AgendaQuickTaskActions,
    val navigation: MyPlateNavigationActions,
    val viewPlans: () -> Unit,
    val loadMoreGroups: () -> Unit = {},
    val loadMoreGroupTasks: (MyPlateGroupIdentity) -> Unit = {},
    val rememberViewport: (MyPlateViewport) -> Unit = {},
    val continueWindow: (MyPlateContinuation) -> Unit = {},
    val openWindowTask: ((String, MyPlateTaskTarget, Long) -> Unit)? = null,
) {
    fun openTask(
        groupKey: String,
        target: MyPlateTaskTarget,
        readerGeneration: Long,
    ) {
        val ownedAction = openWindowTask
        if (ownedAction != null) {
            ownedAction(groupKey, target, readerGeneration)
        } else {
            navigation.openTask(target)
        }
    }
}
