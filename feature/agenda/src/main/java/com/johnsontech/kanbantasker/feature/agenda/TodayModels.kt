package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState

enum class TodayWorkspaceScope {
    CURRENT,
    ALL,
}

enum class TodayFocus(
    val label: String,
) {
    ALL("All"),
    DUE_TODAY("Due today"),
    LISTS("Lists"),
    ATTENTION("Attention"),
    UPCOMING("Upcoming"),
    HIGH("High"),
}

enum class TodaySectionKind {
    OVERDUE,
    DUE_TODAY,
    LISTS,
    ATTENTION,
    UPCOMING,
    HIGH,
}

data class TodayMetrics(
    val today: Int = 0,
    val overdue: Int = 0,
    val highPriority: Int = 0,
    val upcoming: Int = 0,
)

sealed interface TodaySection {
    val kind: TodaySectionKind
    val title: String
    val totalCount: Int
    val expanded: Boolean

    data class Tasks(
        override val kind: TodaySectionKind,
        override val title: String,
        val values: List<KanbanTask>,
        override val totalCount: Int,
        override val expanded: Boolean,
        val nextCursor: String? = null,
        val loading: Boolean = false,
        val error: AppError? = null,
        val paged: Boolean = false,
        val invalidated: Boolean = false,
        val hasEarlier: Boolean = false,
        val hasMore: Boolean = nextCursor != null,
    ) : TodaySection

    data class ListItems(
        val values: List<TaskListItem>,
        override val totalCount: Int,
        override val expanded: Boolean,
    ) : TodaySection {
        override val kind: TodaySectionKind = TodaySectionKind.LISTS
        override val title: String = "List items due today"
    }
}

data class TodayPresentation(
    val metrics: TodayMetrics = TodayMetrics(),
    val sections: List<TodaySection> = emptyList(),
) {
    val isEmpty: Boolean get() = sections.isEmpty()
}

data class TodayTaskIdentity(
    val workspaceId: Int?,
    val taskId: Int,
)

typealias TodayQuickTaskPicker = AgendaQuickTaskPicker
typealias TodayQuickTaskState = AgendaQuickTaskState
typealias TodayBoardRequirement = AgendaBoardRequirement

sealed interface TodayNavigationIntent {
    data object OpenKora : TodayNavigationIntent

    data class OpenTaskEditor(
        val workspaceId: Int,
        val boardId: Int,
    ) : TodayNavigationIntent

    data class OpenBoards(
        val workspaceId: Int?,
        val message: String,
    ) : TodayNavigationIntent
}

data class TodayUiState(
    val agenda: TodayAgenda? = null,
    val pagedContent: TodayPagedContent? = null,
    val workspaces: List<Workspace> = emptyList(),
    val workspaceChoices: WorkspaceChoiceState? = null,
    val selectedWorkspaceId: Int? = null,
    val scope: TodayWorkspaceScope = TodayWorkspaceScope.CURRENT,
    val focus: TodayFocus = TodayFocus.ALL,
    val expandedSections: Set<TodaySectionKind> = emptySet(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val workspaceSelectorVisible: Boolean = false,
    val selectingWorkspace: Boolean = false,
    val failedWorkspaceSelectionId: Int? = null,
    val error: AppError? = null,
    val quickTask: TodayQuickTaskState = TodayQuickTaskState(),
    val boardRequirement: TodayBoardRequirement? = null,
    val navigationIntent: TodayNavigationIntent? = null,
    val readerGeneration: Long = 0,
    val todayOwner: CollectionOwner? = null,
) {
    val allWorkspaces: Boolean get() = scope == TodayWorkspaceScope.ALL
    val selectedWorkspace: Workspace? get() = workspaces.firstOrNull { it.id == selectedWorkspaceId }
    val presentation: TodayPresentation
        get() =
            pagedContent?.present(focus, expandedSections) ?: TodayPresentationPolicy.present(
                agenda = agenda,
                focus = focus,
                expandedSections = expandedSections,
                fallbackWorkspaceId = selectedWorkspaceId.takeIf { scope == TodayWorkspaceScope.CURRENT },
            )
}
