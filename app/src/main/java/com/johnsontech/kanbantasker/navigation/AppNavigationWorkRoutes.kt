@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation3.runtime.NavKey
import com.johnsontech.kanbantasker.canUseMobileLinks
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.ColumnChoiceActions
import com.johnsontech.kanbantasker.core.ui.ErrorState
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraConversationViewModel
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryActions
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryScreen
import com.johnsontech.kanbantasker.feature.ai.KoraLibraryViewModel
import com.johnsontech.kanbantasker.feature.ai.KoraUiEffect
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoActions
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoScreen
import com.johnsontech.kanbantasker.feature.lists.ListActions
import com.johnsontech.kanbantasker.feature.lists.ListConversionAction
import com.johnsontech.kanbantasker.feature.lists.ListConversionActions
import com.johnsontech.kanbantasker.feature.lists.ListEditorAction
import com.johnsontech.kanbantasker.feature.lists.ListEditorActions
import com.johnsontech.kanbantasker.feature.lists.ListItemEditorAction
import com.johnsontech.kanbantasker.feature.lists.ListItemEditorActions
import com.johnsontech.kanbantasker.feature.lists.ListsScreen
import com.johnsontech.kanbantasker.feature.shell.AppRoute
import com.johnsontech.kanbantasker.feature.workspaces.WorkspaceActions
import com.johnsontech.kanbantasker.feature.workspaces.WorkspaceEditorActions
import com.johnsontech.kanbantasker.feature.workspaces.WorkspacesScreen

@Composable
internal fun AppNavigationHost.WorkRoute(
    route: NavKey,
    backStack: MutableList<NavKey>,
) {
    when (route) {
        AppRoute.Workspaces -> WorkspaceRoute(backStack)
        AppRoute.Lists -> ListsRoute(backStack)
        AppRoute.Integrations -> IntegrationsRoute(backStack)
        AppRoute.Kora -> KoraLibraryRoute(backStack)
        AppRoute.KoraNew -> KoraConversationRoute(AppRoute.KoraNew, backStack)
        is AppRoute.KoraConversation -> KoraConversationRoute(route, backStack)
        else -> ErrorState("Unknown work destination.")
    }
}

@Composable
private fun AppNavigationHost.WorkspaceRoute(backStack: MutableList<NavKey>) {
    val state by models.workspaces.state.collectAsState()
    WorkspacesScreen(
        state,
        WorkspaceActions(
            refresh = models.workspaces::refresh,
            select = models.workspaces::select,
            editor =
                WorkspaceEditorActions(
                    openCreate = models.workspaces::openCreateEditor,
                    openEdit = models.workspaces::openEditEditor,
                    setName = models.workspaces::setEditorName,
                    setDescription = models.workspaces::setEditorDescription,
                    save = models.workspaces::saveEditor,
                    retry = models.workspaces::retryEditor,
                    dismiss = models.workspaces::dismissEditor,
                ),
            archive = models.workspaces::archive,
            restore = models.workspaces::restore,
            export = models.workspaces::export,
            requestExportDownload = models.workspaces::requestExportDownload,
            cancelExport = models.workspaces::cancelExport,
            dismissExport = models.workspaces::dismissExport,
            openExportDownload = { platform.browserAuth.openWorkspaceExport(activity, it) },
            consumeExportDownload = models.workspaces::consumeExportDownload,
            requestPermanentDeletion = models.workspaces::requestPermanentDeletion,
            setDeletionConfirmation = models.workspaces::setDeletionConfirmation,
            confirmPermanentDeletion = models.workspaces::confirmPermanentDeletion,
            dismissPermanentDeletion = models.workspaces::dismissPermanentDeletion,
            clearError = models.workspaces::clearError,
            search = models.workspaces::search,
            loadMore = models.workspaces::loadMore,
            startOfList = models.workspaces::startOfList,
            rememberViewport = models.workspaces::rememberViewport,
            loadEarlier = models.workspaces::loadEarlier,
            observe = models.workspaces::observe,
        ),
        onBack = { backStack.popNavigationDestination() },
        errorActions =
            OperationErrorActions(
                retry = models.workspaces::refresh,
                viewPlans = { backStack.add(AppRoute.Billing) },
            ),
    )
}

@Composable
private fun AppNavigationHost.ListsRoute(backStack: MutableList<NavKey>) {
    val state by models.lists.state.collectAsState()
    LaunchedEffect(state.workspaceId) {
        // This ViewModel outlives the route; reload changes made by another client on re-entry.
        state.workspaceId?.let(models.lists::refresh)
    }
    ListsScreen(
        state,
        ListActions(
            refresh = models.lists::refresh,
            setQuery = models.lists::setQuery,
            toggleCompletedFilter = models.lists::toggleCompletedFilter,
            setGrouping = models.lists::setGrouping,
            listEditor =
                ListEditorActions(
                    openCreate = { models.lists.onListEditorAction(ListEditorAction.OpenCreate) },
                    openEdit = { models.lists.onListEditorAction(ListEditorAction.OpenEdit(it)) },
                    changeDraft = { models.lists.onListEditorAction(ListEditorAction.ChangeDraft(it)) },
                    save = { models.lists.onListEditorAction(ListEditorAction.Save) },
                    retry = { models.lists.onListEditorAction(ListEditorAction.Retry) },
                    dismiss = { models.lists.onListEditorAction(ListEditorAction.Dismiss) },
                ),
            itemEditor =
                ListItemEditorActions(
                    openCreate = { models.lists.onListItemEditorAction(ListItemEditorAction.OpenCreate(it)) },
                    openEdit = { models.lists.onListItemEditorAction(ListItemEditorAction.OpenEdit(it)) },
                    changeDraft = { models.lists.onListItemEditorAction(ListItemEditorAction.ChangeDraft(it)) },
                    save = { models.lists.onListItemEditorAction(ListItemEditorAction.Save) },
                    retry = { models.lists.onListItemEditorAction(ListItemEditorAction.Retry) },
                    dismiss = { models.lists.onListItemEditorAction(ListItemEditorAction.Dismiss) },
                ),
            conversion = listConversionActions(),
            archiveList = models.lists::archiveList,
            toggleItem = models.lists::toggleItem,
            archiveItem = models.lists::archiveItem,
            moveItem = models.lists::moveItem,
            clearError = models.lists::clearError,
            paging = models.lists.pagedAction,
        ),
        onBack = { backStack.popNavigationDestination() },
        errorActions =
            OperationErrorActions(
                retry = models.lists::refresh,
                viewPlans = { backStack.add(AppRoute.Billing) },
            ),
    )
}

private fun AppNavigationHost.listConversionActions() =
    ListConversionActions(
        open = { listId, item -> models.lists.onConversionAction(ListConversionAction.Open(listId, item)) },
        selectBoard = { models.lists.onConversionAction(ListConversionAction.SelectBoard(it)) },
        selectColumn = { models.lists.onConversionAction(ListConversionAction.SelectColumn(it)) },
        submit = { models.lists.onConversionAction(ListConversionAction.Submit) },
        retry = { models.lists.onConversionAction(ListConversionAction.Retry) },
        dismiss = { models.lists.onConversionAction(ListConversionAction.Dismiss) },
        showBoards = { models.lists.onConversionAction(ListConversionAction.ShowBoards) },
        showColumns = { models.lists.onConversionAction(ListConversionAction.ShowColumns) },
        hidePicker = { models.lists.onConversionAction(ListConversionAction.HidePicker) },
        selectColumnId = { models.lists.onConversionAction(ListConversionAction.SelectColumnId(it)) },
        boardChoices = models.lists.conversionBoardActions ?: BoardChoiceActions(),
        columnChoices = models.lists.conversionColumnActions ?: ColumnChoiceActions(),
    )

@Composable
private fun AppNavigationHost.IntegrationsRoute(backStack: MutableList<NavKey>) {
    val state by models.todo.state.collectAsState()
    var canConnect by remember(activity) { mutableStateOf(activity.canUseMobileLinks()) }
    LifecycleResumeEffect(key1 = activity) {
        canConnect = activity.canUseMobileLinks()
        onPauseOrDispose { }
    }
    MicrosoftTodoScreen(
        state,
        MicrosoftTodoActions(
            refreshStatus = models.todo::refreshStatus,
            connect = if (canConnect) models.todo::requestConnect else null,
            disconnect = models.todo::disconnect,
            refreshTasks = models.todo::refreshTasks,
            toggleSelection = models.todo::toggleSelection,
            setCompletion = models.todo::setCompletion,
            importDestination = models.todo::onImportDestinationAction,
            requestSingleImport = models.todo::requestSingleImport,
            requestSelectedImport = models.todo::requestSelectedImport,
            confirmImport = models.todo::confirmImport,
            dismissImportSheet = models.todo::dismissImportSheet,
            selectList = models.todo::selectList,
            updateSearch = models.todo::updateSearch,
            toggleToday = models.todo::toggleToday,
            toggleImportant = models.todo::toggleImportant,
            togglePlanned = models.todo::togglePlanned,
            toggleShowCompleted = models.todo::toggleShowCompleted,
            resetFilters = models.todo::resetFilters,
            openListPicker = models.todo::openListPicker,
            dismissListPicker = models.todo::dismissListPicker,
            updateListPickerSearch = models.todo::updateListPickerSearch,
            openFilterSheet = models.todo::openFilterSheet,
            dismissFilterSheet = models.todo::dismissFilterSheet,
            openConnectionSheet = models.todo::openConnectionSheet,
            dismissConnectionSheet = models.todo::dismissConnectionSheet,
            enterSelectionMode = models.todo::enterSelectionMode,
            exitSelectionMode = models.todo::exitSelectionMode,
            selectAllVisible = models.todo::selectAllVisible,
            clearSelection = models.todo::clearSelection,
            showDetails = models.todo::showDetails,
            dismissDetails = models.todo::dismissDetails,
            retry = models.todo::retry,
            dismissError = models.todo::dismissError,
            retryImportDestination = models.todo::retryImportDestination,
            dismissImportDestinationError = models.todo::dismissImportDestinationError,
        ),
        onBack = { backStack.popNavigationDestination() },
        onViewPlans = { backStack.add(AppRoute.Billing) },
    )
}

@Composable
private fun AppNavigationHost.KoraLibraryRoute(backStack: MutableList<NavKey>) {
    val viewModel = hiltViewModel<KoraLibraryViewModel>()
    KoraNetworkAvailabilityEffect(viewModel::refreshAvailability)
    val state by viewModel.state.collectAsState()
    LifecycleResumeEffect(viewModel) {
        viewModel.refreshOnResume()
        onPauseOrDispose { }
    }
    KoraLibraryScreen(
        state = state,
        actions =
            KoraLibraryActions(
                refresh = viewModel::refresh,
                open = { backStack.add(AppRoute.KoraConversation(it)) },
                newConversation = { backStack.add(AppRoute.KoraNew) },
                requestDelete = viewModel.requestDelete,
                requestDeleteAll = viewModel.requestDeleteAll,
                dismissDelete = viewModel.dismissDelete,
                confirmDelete = viewModel.confirmDelete,
                dismissError = viewModel::dismissError,
                loadMore = viewModel::loadMore,
                loadNewer = viewModel::loadNewer,
                observeViewport = viewModel::observeViewport,
                admitWindow = viewModel::canUseWindow,
                admitRow = viewModel::canUseRow,
                admitDelete = viewModel::canUseDelete,
                openOwned = { rendered, id -> viewModel.openOwned(rendered, id) { backStack.add(AppRoute.KoraConversation(it)) } },
            ),
        onBack = { backStack.popNavigationDestination() },
        onViewPlans = { backStack.add(AppRoute.Billing) },
    )
}

@Composable
private fun AppNavigationHost.KoraConversationRoute(
    route: AppRoute,
    backStack: MutableList<NavKey>,
) {
    val viewModel = hiltViewModel<KoraConversationViewModel>()
    KoraNetworkAvailabilityEffect(viewModel::refreshAvailability)
    androidx.compose.runtime.DisposableEffect(viewModel) {
        onDispose { viewModel.cancelTaskNavigation() }
    }
    val state by viewModel.state.collectAsState()
    val conversationId = (route as? AppRoute.KoraConversation)?.conversationId
    LaunchedEffect(route) {
        viewModel.configureWorkspaceSelection(route == AppRoute.KoraNew)
    }
    LaunchedEffect(state.workspaceId, conversationId) {
        if (state.workspaceId != null && conversationId != null && state.current?.id != conversationId) {
            viewModel.open(conversationId)
        }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect -> handleKoraEffect(effect, backStack) }
    }
    KoraConversationScreen(
        state,
        koraActions(viewModel),
        navigation =
            KoraConversationNavigation(
                back = { backStack.popNavigationDestination() },
                newConversation = {
                    if (route != AppRoute.KoraNew) backStack.add(AppRoute.KoraNew)
                },
                viewPlans = { backStack.add(AppRoute.Billing) },
            ),
    )
}

private fun koraActions(viewModel: KoraConversationViewModel) =
    KoraActions(
        boardChoices =
            BoardChoiceActions(
                search = viewModel::searchBoardChoices,
                loadMore = viewModel::loadMoreBoardChoices,
                retry = viewModel::retryBoardChoices,
                loadEarlier = viewModel::loadEarlierBoardChoices,
                observe = viewModel::observeBoardChoices,
            ),
        openBoardChoices = viewModel::openBoardChoices,
        closeBoardChoices = viewModel::closeBoardChoices,
        workspaceChoices =
            viewModel.workspaceChoiceActions(),
        newConversation = viewModel::newConversation,
        loadOlderMessages = viewModel::loadOlderMessages,
        loadNewerMessages = viewModel::loadNewerMessages,
        observeMessageViewport = viewModel::observeMessageViewport,
        resumePendingActions = viewModel::resumePendingActions,
        openWorkspaceSelector = viewModel::openWorkspaceSelector,
        dismissWorkspaceSelector = viewModel::dismissWorkspaceSelector,
        selectWorkspace = viewModel::selectWorkspace,
        selectBoard = viewModel::selectBoard,
        updateDraft = viewModel::updateDraft,
        estimate = viewModel::estimate,
        send = viewModel::send,
        quote = viewModel::quote,
        clearQuote = viewModel::clearQuote,
        executeAction = viewModel::executeAction,
        requestDeleteCurrent = viewModel::requestDeleteCurrent,
        dismissDelete = viewModel::dismissDelete,
        confirmDelete = viewModel::confirmDelete,
        copyText = viewModel::copyText,
        reportResponse = viewModel::reportResponse,
        openLink = viewModel::openLink,
        retry = viewModel::retry,
        refresh = viewModel::refresh,
        refreshCredits = viewModel::refreshCredits,
        dismissError = viewModel::dismissError,
    )

private fun AppNavigationHost.handleKoraEffect(
    effect: KoraUiEffect,
    backStack: MutableList<NavKey>,
) {
    when (effect) {
        is KoraUiEffect.ReportResponse -> backStack.add(AppRoute.ReportKoraResponse(effect.report))
        is KoraUiEffect.CopyText -> platform.copyText(effect.text)
        is KoraUiEffect.OpenUri -> platform.openExternalUri(effect.uri)
        is KoraUiEffect.OpenTask -> backStack.openVerifiedKoraTask(effect)
        is KoraUiEffect.ConversationReady -> {
            if (backStack.lastOrNull() == AppRoute.KoraNew) {
                backStack[backStack.lastIndex] = AppRoute.KoraConversation(effect.conversationId)
            }
        }
    }
}

internal fun MutableList<NavKey>.openVerifiedKoraTask(target: KoraUiEffect.OpenTask) {
    // The ViewModel has resolved current task access. Do not navigate again after the chat has left the foreground.
    if (lastOrNull() is AppRoute.KoraConversation || lastOrNull() == AppRoute.KoraNew) {
        add(AppRoute.TaskEditor(target.workspaceId, target.boardId, target.taskId))
    }
}
