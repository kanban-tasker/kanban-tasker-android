@file:Suppress("LongMethod", "MagicNumber", "TooManyFunctions")

package com.johnsontech.kanbantasker.store

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.billing.PlayStoreState
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import com.johnsontech.kanbantasker.feature.agenda.AgendaQuickTaskActions
import com.johnsontech.kanbantasker.feature.agenda.CalendarActions
import com.johnsontech.kanbantasker.feature.agenda.CalendarScreen
import com.johnsontech.kanbantasker.feature.agenda.CalendarUiState
import com.johnsontech.kanbantasker.feature.agenda.MyPlateActions
import com.johnsontech.kanbantasker.feature.agenda.MyPlateFilterActions
import com.johnsontech.kanbantasker.feature.agenda.MyPlateNavigationActions
import com.johnsontech.kanbantasker.feature.agenda.MyPlateScreen
import com.johnsontech.kanbantasker.feature.agenda.MyPlateUiState
import com.johnsontech.kanbantasker.feature.agenda.MyPlateWorkspaceActions
import com.johnsontech.kanbantasker.feature.agenda.SchedulerScreen
import com.johnsontech.kanbantasker.feature.agenda.TodayActions
import com.johnsontech.kanbantasker.feature.agenda.TodayNavigationActions
import com.johnsontech.kanbantasker.feature.agenda.TodayScreen
import com.johnsontech.kanbantasker.feature.agenda.TodaySectionKind
import com.johnsontech.kanbantasker.feature.agenda.TodayUiState
import com.johnsontech.kanbantasker.feature.agenda.TodayWorkspaceActions
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraUiState
import com.johnsontech.kanbantasker.feature.ai.KoraWorkspaceSummary
import com.johnsontech.kanbantasker.feature.billing.BillingScreen
import com.johnsontech.kanbantasker.feature.billing.BillingUiState
import com.johnsontech.kanbantasker.feature.boards.BoardColumnActions
import com.johnsontech.kanbantasker.feature.boards.BoardContentActions
import com.johnsontech.kanbantasker.feature.boards.BoardNavigationActions
import com.johnsontech.kanbantasker.feature.boards.BoardUiState
import com.johnsontech.kanbantasker.feature.boards.KanbanBoardScreen
import com.johnsontech.kanbantasker.feature.boards.TaskBoardOption
import com.johnsontech.kanbantasker.feature.boards.TaskColumnOption
import com.johnsontech.kanbantasker.feature.boards.TaskEditorAction
import com.johnsontech.kanbantasker.feature.boards.TaskEditorScreen
import com.johnsontech.kanbantasker.feature.boards.TaskEditorUiState
import com.johnsontech.kanbantasker.feature.lists.ListActions
import com.johnsontech.kanbantasker.feature.lists.ListConversionActions
import com.johnsontech.kanbantasker.feature.lists.ListEditorActions
import com.johnsontech.kanbantasker.feature.lists.ListGrouping
import com.johnsontech.kanbantasker.feature.lists.ListItemEditorActions
import com.johnsontech.kanbantasker.feature.lists.ListsScreen
import com.johnsontech.kanbantasker.feature.lists.ListsUiState
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.TimeZone

class StoreScreenshotActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Locale.setDefault(Locale.US)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        enableEdgeToEdge()
        val story = StoreScreenshotStory.from(intent.getStringExtra(EXTRA_STORY))
        reportStoreScreenshotFrame(window.decorView, story, intent.getStringExtra("captureId"))
        setContent {
            KanbanTaskerTheme(darkTheme = true, dynamicColor = false) {
                StoreScreenshotStoryContent(story)
            }
        }
    }

    companion object {
        const val EXTRA_STORY = "story"
    }
}

internal enum class StoreScreenshotStory(
    val wireValue: String,
) {
    TODAY("today"),
    BOARD("board"),
    MY_PLATE("my-plate"),
    CALENDAR("calendar"),
    TASK("task"),
    LISTS("lists"),
    KORA("kora"),
    BILLING("billing"),
    SCHEDULER("scheduler"),
    ;

    companion object {
        fun from(value: String?): StoreScreenshotStory = entries.firstOrNull { it.wireValue == value } ?: TODAY
    }
}

@Composable
private fun StoreScreenshotStoryContent(story: StoreScreenshotStory) {
    when (story) {
        StoreScreenshotStory.TODAY -> TodayScreen(todayState(), todayActions())
        StoreScreenshotStory.BOARD ->
            CompositionLocalProvider(LocalTaskDisplayPreferences provides TaskDisplayPreferences(boardLayout = BoardLayout.BOARD)) {
                KanbanBoardScreen(boardState(), boardNavigationActions(), boardContentActions(), boardColumnActions())
            }
        StoreScreenshotStory.SCHEDULER ->
            SchedulerScreen(schedulerScreenshotState(), schedulerScreenshotActions(), onOpenTask = {}, onCreateSlot = {}, onBack = {})
        StoreScreenshotStory.MY_PLATE -> MyPlateScreen(myPlateState(), myPlateActions())
        StoreScreenshotStory.CALENDAR ->
            CalendarScreen(
                calendarState = calendarState(),
                calendarActions = calendarActions(),
                onOpenTask = {},
                onOpenScheduler = {},
            )
        StoreScreenshotStory.TASK -> TaskEditorScreen(taskEditorState(), onBack = {}, onAction = ::ignoreTaskEditorAction)
        StoreScreenshotStory.LISTS -> ListsScreen(listsState(), listActions(), onBack = {})
        StoreScreenshotStory.KORA ->
            KoraConversationScreen(
                state = koraState(),
                actions = koraActions(),
                navigation = KoraConversationNavigation(back = {}, newConversation = {}),
            )
        StoreScreenshotStory.BILLING ->
            BillingScreen(
                state = billingState(),
                canPurchase = { false },
                onPurchase = {},
                onManage = {},
                onRefresh = {},
                onBack = {},
            )
    }
}

private fun todayState() =
    TodayUiState(
        agenda = StoreScreenshotFixtures.todayAgenda,
        workspaces = listOf(StoreScreenshotFixtures.workspace),
        selectedWorkspaceId = StoreScreenshotFixtures.workspace.id,
        expandedSections = TodaySectionKind.entries.toSet(),
        loading = false,
    )

private fun myPlateState() =
    MyPlateUiState(
        agenda = StoreScreenshotFixtures.myPlateAgenda,
        workspaces = listOf(StoreScreenshotFixtures.workspace),
        selectedWorkspaceId = StoreScreenshotFixtures.workspace.id,
        loading = false,
    )

private fun calendarState() =
    CalendarUiState(
        agenda = StoreScreenshotFixtures.calendarAgenda,
        workspaceId = StoreScreenshotFixtures.workspace.id,
        month = YearMonth.of(2026, 9),
        selectedDate = LocalDate.of(2026, 9, 16),
        today = LocalDate.of(2026, 9, 16),
        loading = false,
    )

private fun boardState() =
    BoardUiState(
        workspaceId = StoreScreenshotFixtures.workspace.id,
        boardId = StoreScreenshotFixtures.board.id,
        read =
            fixtureBoardRead(
                StoreScreenshotFixtures.board,
                StoreScreenshotFixtures.columns,
                StoreScreenshotFixtures.boardSnapshot.tasks,
            ),
        tagCatalog = StoreScreenshotFixtures.tags,
    )

private fun taskEditorState(): TaskEditorUiState {
    val task = StoreScreenshotFixtures.featuredTask
    return TaskEditorUiState(
        workspaceId = StoreScreenshotFixtures.workspace.id,
        routeBoardId = StoreScreenshotFixtures.board.id,
        boardId = StoreScreenshotFixtures.board.id,
        originBoardId = StoreScreenshotFixtures.board.id,
        requestedTaskId = task.id,
        taskId = task.id,
        task = task,
        boardOptions = listOf(TaskBoardOption(StoreScreenshotFixtures.board.id, StoreScreenshotFixtures.board.name)),
        columnOptions = StoreScreenshotFixtures.columns.map { TaskColumnOption(it.id, it.columnName) },
        title = task.title,
        description = task.description.orEmpty(),
        category = task.category,
        priority = task.effectivePriority,
        availableTags = StoreScreenshotFixtures.tags,
        selectedTagNames = task.tagList,
        dueAt = task.dueAt,
        newStepTitle = "",
    )
}

private fun listsState() =
    ListsUiState(
        workspaceId = StoreScreenshotFixtures.workspace.id,
        lists = StoreScreenshotFixtures.lists,
        boards = listOf(StoreScreenshotFixtures.board),
        loading = false,
        grouping = ListGrouping.MANUAL,
    )

private fun koraState() =
    KoraUiState(
        workspaceId = StoreScreenshotFixtures.workspace.id,
        workspaceName = StoreScreenshotFixtures.workspace.name,
        workspaces = listOf(KoraWorkspaceSummary(StoreScreenshotFixtures.workspace.id, StoreScreenshotFixtures.workspace.name, 3, 3)),
        boards = listOf(StoreScreenshotFixtures.board),
        selectedBoardId = StoreScreenshotFixtures.board.id,
        contextAvailable = true,
        current = StoreScreenshotFixtures.koraConversation,
        loading = false,
        creditsRemaining = 2_500,
        aiEnabled = true,
    )

private fun billingState() =
    BillingUiState(
        overview = StoreScreenshotFixtures.billingOverview,
        playState = PlayStoreState.Ready,
        offers =
            listOf(
                PlayStoreOffer(
                    "personal_monthly",
                    PlayProductType.SUBSCRIPTION,
                    "Kanban Tasker Personal",
                    "Monthly Personal subscription",
                    "$5.99",
                    "monthly",
                ),
                PlayStoreOffer("ai_credits_500", PlayProductType.ONE_TIME, "500 AI Credits", "One-time credit pack", "$4.99"),
                PlayStoreOffer("ai_credits_1500", PlayProductType.ONE_TIME, "1,500 AI Credits", "One-time credit pack", "$12.99"),
            ),
        loading = false,
    )

private fun todayActions() =
    TodayActions(
        refresh = {},
        dismissError = {},
        setFocus = {},
        toggleSection = {},
        openTask = {},
        openLists = {},
        workspace = TodayWorkspaceActions({}, {}, {}, {}),
        quickTask = AgendaQuickTaskActions({}, {}, {}, {}, {}, {}, {}),
        navigation = TodayNavigationActions({}, {}, {}),
    )

private fun myPlateActions() =
    MyPlateActions(
        setQuery = {},
        setGrouping = {},
        toggleGroup = {},
        refresh = {},
        dismissError = {},
        workspace = MyPlateWorkspaceActions({}, {}, {}, {}, {}),
        filters = MyPlateFilterActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}),
        quickTask = AgendaQuickTaskActions({}, {}, {}, {}, {}, {}, {}),
        navigation = MyPlateNavigationActions({}, {}, {}, {}),
        viewPlans = {},
    )

private fun calendarActions() = CalendarActions({}, {}, {})

private fun boardNavigationActions() = BoardNavigationActions({}, {}, {}, {}, {})

private fun boardContentActions() =
    BoardContentActions(
        refresh = {},
        search = {},
        toggleArchived = {},
        sort = {},
        selectColumn = {},
        toggleColumn = {},
        moveTask = {},
        showTaskReorder = {},
        hideTaskReorder = {},
        dismissTaskOrderDiscard = {},
        discardTaskOrder = {},
        moveTaskInDraft = { _, _ -> },
        saveTaskOrder = {},
        clearError = {},
    )

private fun boardColumnActions() =
    BoardColumnActions(
        showManager = {},
        hideManager = {},
        create = {},
        edit = {},
        dismissEditor = {},
        updateName = {},
        updateWipLimit = {},
        updateCompleted = {},
        updateArchive = {},
        save = {},
        delete = {},
        move = { _, _ -> },
        saveOrder = {},
        dismissOrderDiscard = {},
        discardOrder = {},
    )

private fun listActions() =
    ListActions(
        refresh = {},
        setQuery = {},
        toggleCompletedFilter = {},
        setGrouping = {},
        listEditor = ListEditorActions({}, {}, {}, {}, {}, {}),
        itemEditor = ListItemEditorActions({}, {}, {}, {}, {}, {}),
        conversion = ListConversionActions({ _, _ -> }, {}, {}, {}, {}, {}),
        archiveList = {},
        toggleItem = { _, _ -> },
        archiveItem = { _, _ -> },
        moveItem = { _, _, _ -> },
        clearError = {},
    )

private fun koraActions() =
    KoraActions(
        newConversation = {},
        send = {},
        quote = {},
        clearQuote = {},
        executeAction = {},
        requestDeleteCurrent = {},
        retry = {},
        refresh = {},
    )

private fun ignoreTaskEditorAction(
    @Suppress("UNUSED_PARAMETER") action: TaskEditorAction,
) = Unit
