@file:Suppress("FunctionNaming", "ktlint:standard:function-naming")

package com.johnsontech.kanbantasker.navigation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import com.johnsontech.kanbantasker.BuildConfig
import com.johnsontech.kanbantasker.announcements.GlobalAnnouncementActions
import com.johnsontech.kanbantasker.announcements.GlobalAnnouncementCoordinator
import com.johnsontech.kanbantasker.announcements.GlobalAnnouncementHost
import com.johnsontech.kanbantasker.attachment.AttachmentPickerHost
import com.johnsontech.kanbantasker.canUseMobileLinks
import com.johnsontech.kanbantasker.core.auth.BrowserAuthLauncher
import com.johnsontech.kanbantasker.core.billing.PlayBillingManager
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.ui.ErrorState
import com.johnsontech.kanbantasker.feature.account.AccountFlowCoordinator
import com.johnsontech.kanbantasker.feature.account.UpgradeWhatsNew
import com.johnsontech.kanbantasker.feature.agenda.CalendarViewModel
import com.johnsontech.kanbantasker.feature.agenda.MyPlateViewModel
import com.johnsontech.kanbantasker.feature.agenda.SchedulerViewModel
import com.johnsontech.kanbantasker.feature.agenda.TodayUiState
import com.johnsontech.kanbantasker.feature.agenda.TodayViewModel
import com.johnsontech.kanbantasker.feature.billing.BillingViewModel
import com.johnsontech.kanbantasker.feature.boards.BoardViewModel
import com.johnsontech.kanbantasker.feature.boards.BoardsViewModel
import com.johnsontech.kanbantasker.feature.boards.TagCatalogViewModel
import com.johnsontech.kanbantasker.feature.boards.TaskEditorAction
import com.johnsontech.kanbantasker.feature.boards.TaskEditorViewModel
import com.johnsontech.kanbantasker.feature.integrations.MicrosoftTodoViewModel
import com.johnsontech.kanbantasker.feature.lists.ListsViewModel
import com.johnsontech.kanbantasker.feature.shell.AdaptiveShell
import com.johnsontech.kanbantasker.feature.shell.AppRoute
import com.johnsontech.kanbantasker.feature.shell.topLevelDestination
import com.johnsontech.kanbantasker.feature.workspaces.WorkspacesViewModel
import com.johnsontech.kanbantasker.ui.AppViewModel
import kotlinx.coroutines.flow.StateFlow

private val TOP_LEVEL_ROUTES: Set<NavKey> =
    setOf(AppRoute.Today, AppRoute.Boards, AppRoute.MyPlate, AppRoute.Calendar, AppRoute.Scheduler, AppRoute.More)
private val WORK_ROUTES: Set<NavKey> = setOf(AppRoute.Workspaces, AppRoute.Lists, AppRoute.Integrations, AppRoute.Kora)
private val ACCOUNT_ROUTES: Set<NavKey> =
    setOf(AppRoute.Billing, AppRoute.AccountSettings, AppRoute.Feedback, AppRoute.DeleteAccount)

@Suppress("LongParameterList")
internal data class AppNavigationModels(
    val app: AppViewModel,
    private val workspacesModel: Lazy<WorkspacesViewModel>,
    private val boardsModel: Lazy<BoardsViewModel>,
    val board: BoardViewModel,
    val taskEditor: TaskEditorViewModel,
    val tags: TagCatalogViewModel,
    val today: TodayViewModel,
    private val myPlateModel: Lazy<MyPlateViewModel>,
    private val calendarModel: Lazy<CalendarViewModel>,
    val scheduler: SchedulerViewModel,
    private val listsModel: Lazy<ListsViewModel>,
    private val todoModel: Lazy<MicrosoftTodoViewModel>,
    val billing: BillingViewModel,
    val announcements: GlobalAnnouncementCoordinator,
    val accountFlows: AccountFlowCoordinator,
) {
    // Defer these workspace observers until navigation or an explicit refresh needs them.
    val workspaces by workspacesModel
    val boards by boardsModel
    val lists by listsModel
    val todo by todoModel

    // Once opened, keep observing delayed browser launches even after leaving Integrations.
    fun activeTodo(onIntegrations: Boolean): MicrosoftTodoViewModel? {
        if (onIntegrations || todoModel.isInitialized()) app.observeTodoConnect = true
        return if (app.observeTodoConnect) todo else null
    }

    val myPlate by myPlateModel
    val calendar by calendarModel
}

@Suppress("LongParameterList")
internal data class AppNavigationPlatform(
    val environment: EnvironmentConfig,
    val browserAuth: BrowserAuthLauncher,
    val playBilling: PlayBillingManager,
    val callbacks: StateFlow<MobileCallback?>,
    val appleDeletionGrant: StateFlow<String?>,
    val identityUnlinkGrant: StateFlow<String?>,
    val todayNavigationRequest: StateFlow<Long?>,
    val billingTestNavigationRequest: StateFlow<Long?>,
    val consumeCallback: () -> Unit,
    val clearAppleDeletionGrant: () -> Unit,
    val clearIdentityUnlinkGrant: () -> Unit,
    val consumeTodayNavigationRequest: (Long) -> Unit,
    val consumeBillingTestNavigationRequest: (Long) -> Unit,
    val accountDeleted: (AccountDeletionResult) -> Unit,
    val logout: () -> Unit,
    val linkMicrosoft: () -> Unit,
    val linkGoogle: () -> Unit,
    val reauthorizeIdentityUnlinkWithMicrosoft: (Int) -> Unit,
    val reauthorizeIdentityUnlinkWithGoogle: (Int) -> Unit,
    val requestNotificationPermission: () -> Unit,
    val openDownloadedAttachment: (DownloadedAttachment) -> Unit,
    val shareDownloadedAttachment: (DownloadedAttachment) -> Unit,
    val copyText: (String) -> Unit,
    val openExternalUri: (String) -> Unit,
    val openPlayListing: () -> Unit,
)

internal class AppNavigationHost(
    internal val activity: ComponentActivity,
    internal val models: AppNavigationModels,
    internal val platform: AppNavigationPlatform,
) {
    @Composable
    fun Content() {
        val backStack = rememberNavBackStack(AppRoute.Today)
        val snackbarHostState = remember { SnackbarHostState() }
        BindNavigationEffects(backStack, snackbarHostState)
        AgendaClockObserver(onChanged = {
            models.today.refresh()
            models.myPlate.refresh()
            models.calendar.refresh()
            models.scheduler.refreshTimeZone()
        })
        val current = backStack.lastOrNull() as? AppRoute ?: AppRoute.Today
        LaunchedEffect(current) {
            models.scheduler.setActive(current == AppRoute.Scheduler)
            if (current == AppRoute.Today) models.today.onActivated()
        }
        val topLevel = current.topLevelDestination()
        val announcementState by models.announcements.state.collectAsState()
        if (current == AppRoute.Today && announcementState.current == null &&
            !announcementState.refreshing && announcementState.error == null
        ) {
            UpgradeWhatsNew(BuildConfig.VERSION_NAME, platform.openExternalUri)
        }
        GlobalAnnouncementHost(
            state = announcementState,
            actions =
                GlobalAnnouncementActions(
                    dismiss = models.announcements::dismiss,
                    openUrl = platform.openExternalUri,
                    retry = models.announcements::refresh,
                    viewPlans = { backStack.navigateToSingleDestination(AppRoute.Billing) },
                    dismissError = models.announcements::consumeError,
                ),
        ) {
            Box(Modifier.fillMaxSize()) {
                if (topLevel == null) {
                    Navigation(backStack)
                } else {
                    AdaptiveShell(
                        current = topLevel,
                        onDestination = { destination ->
                            backStack.clear()
                            backStack.add(destination.route())
                        },
                        modifier = Modifier.fillMaxSize(),
                    ) { Navigation(backStack) }
                }
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }

    @Composable
    private fun BindNavigationEffects(
        backStack: MutableList<NavKey>,
        snackbarHostState: SnackbarHostState,
    ) {
        val callbackEvent by platform.callbacks.collectAsState()
        val taskDeepLink by models.app.taskDeepLink.collectAsState()
        val taskDeepLinkFailure by models.app.taskDeepLinkFailure.collectAsState()
        val todayNavigationRequest by platform.todayNavigationRequest.collectAsState()
        val billingTestNavigationRequest by platform.billingTestNavigationRequest.collectAsState()
        val noticeEvent by models.accountFlows.notice.collectAsState()
        val hasTaskEditorRoute = backStack.hasTaskEditorRoute()

        LaunchedEffect(noticeEvent) {
            val notice = noticeEvent ?: return@LaunchedEffect
            if (models.accountFlows.isCurrent(notice)) {
                snackbarHostState.showSnackbar(notice.message, duration = SnackbarDuration.Short)
            }
            models.accountFlows.consumeNotice(notice)
        }
        LaunchedEffect(todayNavigationRequest) {
            todayNavigationRequest?.let { request ->
                backStack.clear()
                backStack.add(AppRoute.Today)
                platform.consumeTodayNavigationRequest(request)
            }
        }
        LaunchedEffect(billingTestNavigationRequest) {
            billingTestNavigationRequest?.let { request ->
                backStack.clear()
                backStack.add(AppRoute.Billing)
                platform.consumeBillingTestNavigationRequest(request)
            }
        }
        LaunchedEffect(callbackEvent) { handleCallbackEvent(callbackEvent, backStack) }
        LaunchedEffect(taskDeepLink) {
            taskDeepLink?.let { target ->
                backStack.add(AppRoute.TaskEditor(target.workspaceId, target.boardId, target.taskId))
                models.app.consumeTaskDeepLinkNotice(target)
            }
        }
        TaskDeepLinkFailureEffect(taskDeepLinkFailure, snackbarHostState, models.app::consumeTaskDeepLinkNotice)
        LaunchedEffect(hasTaskEditorRoute) {
            if (!hasTaskEditorRoute) models.taskEditor.close()
        }
    }

    private fun handleCallbackEvent(
        callbackEvent: MobileCallback?,
        backStack: MutableList<NavKey>,
    ) {
        when (callbackEvent?.flow) {
            MobileCallbackFlow.Link -> {
                backStack.navigateToSingleDestination(AppRoute.AccountSettings)
            }
            MobileCallbackFlow.MicrosoftTodo -> {
                // The activity delegate can be new even when the retained ViewModel is not.
                models.todo.refreshStatus()
                backStack.add(AppRoute.Integrations)
            }
            MobileCallbackFlow.ReauthorizeDelete -> backStack.navigateToSingleDestination(AppRoute.DeleteAccount)
            MobileCallbackFlow.ReauthorizeUnlink -> backStack.navigateToSingleDestination(AppRoute.AccountSettings)
            MobileCallbackFlow.Login, null -> Unit
        }
        platform.consumeCallback()
    }

    @Composable
    private fun Navigation(backStack: MutableList<NavKey>) {
        val todo = models.activeTodo(AppRoute.Integrations in backStack)
        val todoUrl =
            todo
                ?.state
                ?.collectAsState()
                ?.value
                ?.connectUrl
        val billingState by models.billing.state.collectAsState()

        AttachmentPickerHost(
            onAttachmentsSelected = { contentUris ->
                models.taskEditor.onAction(TaskEditorAction.SelectAttachments(contentUris))
            },
        ) { openAttachmentPicker ->
            NavDisplay(
                backStack = backStack,
                onBack = { backStack.popNavigationDestination() },
                entryDecorators = rememberAppNavigationEntryDecorators(),
                entryProvider = { route ->
                    NavEntry(route) {
                        RouteContent(route, backStack, openAttachmentPicker)
                    }
                },
            )
        }
        HandleExternalUrls(
            activity,
            platform.browserAuth,
            todoUrl,
            billingState.managementUrl,
        ) {
            todo?.consumeConnectUrl()
            models.billing.consumeManagementUrl()
        }
    }

    @Composable
    private fun RouteContent(
        route: NavKey,
        backStack: MutableList<NavKey>,
        onChooseAttachment: () -> Unit,
    ) {
        when {
            route in TOP_LEVEL_ROUTES -> TopLevelRoute(route, backStack)
            route.isWorkDestination() -> WorkRoute(route, backStack)
            route in ACCOUNT_ROUTES || route is AppRoute.ReportKoraResponse -> AccountRoute(route, backStack)
            route is AppRoute.Board || route is AppRoute.Tags || route is AppRoute.TaskEditor ->
                BoardDetailRoute(route, backStack, onChooseAttachment)
            else -> ErrorState("Unknown navigation destination.")
        }
    }
}

private fun NavKey.isWorkDestination(): Boolean = this in WORK_ROUTES || isKoraConversationDestination()

private fun NavKey.isKoraConversationDestination(): Boolean = this is AppRoute.KoraNew || this is AppRoute.KoraConversation

internal fun MutableList<NavKey>.popNavigationDestination() {
    if (size > 1) removeAt(lastIndex)
}

internal fun MutableList<NavKey>.navigateToSingleDestination(destination: NavKey) {
    val existingIndex = indexOfLast { it == destination }
    if (existingIndex < 0) {
        add(destination)
        return
    }
    while (lastIndex > existingIndex) removeAt(lastIndex)
}

internal fun List<NavKey>.hasTaskEditorRoute(): Boolean = any { it is AppRoute.TaskEditor }

@Composable
@Suppress("LongParameterList")
private fun HandleExternalUrls(
    activity: ComponentActivity,
    browserAuth: BrowserAuthLauncher,
    todoUrl: String?,
    managementUrl: String?,
    consumed: () -> Unit,
) {
    LaunchedEffect(todoUrl, managementUrl) {
        if (todoUrl.isNullOrBlank() && managementUrl.isNullOrBlank()) return@LaunchedEffect
        when {
            !todoUrl.isNullOrBlank() && activity.canUseMobileLinks() -> browserAuth.launch(activity, todoUrl)
            !managementUrl.isNullOrBlank() -> browserAuth.launch(activity, managementUrl)
        }
        consumed()
    }
}

internal fun todayTasks(state: TodayUiState): List<KanbanTask> =
    state.agenda?.let { it.dueToday + it.overdue + it.upcoming + it.highPriority }.orEmpty()

internal fun navigateToTask(
    tasks: List<KanbanTask>,
    id: Int,
    backStack: MutableList<NavKey>,
    boards: BoardsViewModel,
) {
    val task = tasks.firstOrNull { it.id == id } ?: return
    val workspaceId = task.workspaceId ?: boards.state.value.workspaceId ?: return
    backStack.add(AppRoute.TaskEditor(workspaceId, task.boardId, task.id))
}
