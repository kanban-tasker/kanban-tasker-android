package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MyPlateAgenda
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState

enum class MyPlateWorkspaceScope {
    CURRENT,
    ALL,
}

enum class MyPlatePriorityFilter(
    val label: String,
    val priority: Priority?,
) {
    ANY("Any priority", null),
    CRITICAL("Critical", Priority.CRITICAL),
    HIGH("High", Priority.HIGH),
    MEDIUM("Medium", Priority.MEDIUM),
    LOW("Low", Priority.LOW),
    NONE("None", Priority.NONE),
}

data class MyPlateBoardIdentity(
    val workspaceId: Int?,
    val boardId: Int,
)

data class MyPlateFilters(
    val board: MyPlateBoardIdentity? = null,
    val priority: MyPlatePriorityFilter = MyPlatePriorityFilter.ANY,
    val includeArchived: Boolean = false,
) {
    val activeCount: Int
        get() =
            listOf(
                board != null,
                priority != MyPlatePriorityFilter.ANY,
                includeArchived,
            ).count { it }
}

data class MyPlateTaskIdentity(
    val workspaceId: Int?,
    val taskId: Int,
) {
    val stableKey: String get() = "${workspaceId ?: "unknown"}:$taskId"
}

data class MyPlateTaskTarget(
    val workspaceId: Int,
    val boardId: Int,
    val taskId: Int,
)

data class MyPlateTaskItem(
    val task: KanbanTask,
    val identity: MyPlateTaskIdentity,
    val target: MyPlateTaskTarget?,
)

data class MyPlateMetrics(
    val open: Int = 0,
    val overdue: Int = 0,
    val high: Int = 0,
)

data class MyPlateBoardOption(
    val identity: MyPlateBoardIdentity,
    val name: String,
    val workspaceName: String?,
) {
    val displayName: String
        get() =
            workspaceName
                ?.takeIf(String::isNotBlank)
                ?.let { "$name · $it" }
                ?: name
}

data class MyPlateGroupIdentity(
    val grouping: MyPlateGrouping,
    val value: String,
) {
    val stableKey: String get() = "${grouping.name}:$value"
}

data class MyPlateTaskGroup(
    val identity: MyPlateGroupIdentity,
    val title: String,
    val tasks: List<MyPlateTaskItem>,
    val totalCount: Int,
    val expanded: Boolean,
    val nextCursor: String? = null,
    val loading: Boolean = false,
    val error: AppError? = null,
    val paged: Boolean = false,
    val invalidated: Boolean = false,
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = nextCursor != null,
)

data class MyPlatePresentation(
    val totalCount: Int = 0,
    val visibleCount: Int = 0,
    val metrics: MyPlateMetrics = MyPlateMetrics(),
    val boardOptions: List<MyPlateBoardOption> = emptyList(),
    val groups: List<MyPlateTaskGroup> = emptyList(),
) {
    val isEmpty: Boolean get() = visibleCount == 0
}

sealed interface MyPlateNavigationIntent {
    data class OpenTaskEditor(
        val workspaceId: Int,
        val boardId: Int,
    ) : MyPlateNavigationIntent

    data class OpenBoards(
        val workspaceId: Int?,
        val message: String,
    ) : MyPlateNavigationIntent
}

data class MyPlateUiState(
    val agenda: MyPlateAgenda? = null,
    val pagedContent: MyPlatePagedContent? = null,
    val boardPage: MyPlateBoardPage = MyPlateBoardPage(),
    val queryChanging: Boolean = false,
    val workspaces: List<Workspace> = emptyList(),
    val workspaceChoices: WorkspaceChoiceState? = null,
    val selectedWorkspaceId: Int? = null,
    val scope: MyPlateWorkspaceScope = MyPlateWorkspaceScope.CURRENT,
    val query: String = "",
    val filters: MyPlateFilters = MyPlateFilters(),
    val filterDraft: MyPlateFilters? = null,
    val grouping: MyPlateGrouping = MyPlateGrouping.DUE,
    val expandedGroups: Set<MyPlateGroupIdentity> = emptySet(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val workspaceSelectorVisible: Boolean = false,
    val selectingWorkspace: Boolean = false,
    val failedWorkspaceSelectionId: Int? = null,
    val error: AppError? = null,
    val quickTask: AgendaQuickTaskState = AgendaQuickTaskState(),
    val boardRequirement: AgendaBoardRequirement? = null,
    val navigationIntent: MyPlateNavigationIntent? = null,
    val readerGeneration: Long = 0,
    val authorityGeneration: Long = 0,
    val myPlateOwner: com.johnsontech.kanbantasker.core.model.CollectionOwner? = null,
) {
    val allWorkspaces: Boolean get() = scope == MyPlateWorkspaceScope.ALL
    val priority: String? get() = filters.priority.priority?.wireValue
    val selectedWorkspace: Workspace? get() = workspaces.firstOrNull { it.id == selectedWorkspaceId }
    val hasContent: Boolean get() = agenda != null || pagedContent != null
    val presentation: MyPlatePresentation
        get() =
            pagedContent?.presentation(grouping, expandedGroups, boardPage.options) ?: MyPlatePresentationPolicy.present(
                MyPlatePresentationRequest(
                    agenda = agenda,
                    query = query,
                    filters = filters,
                    grouping = grouping,
                    expandedGroups = expandedGroups,
                    context =
                        MyPlatePresentationContext(
                            fallbackWorkspaceId =
                                selectedWorkspaceId.takeIf {
                                    scope == MyPlateWorkspaceScope.CURRENT
                                },
                        ),
                ),
            )
}

enum class MyPlateGrouping(
    val label: String,
) {
    DUE("Due"),
    BOARD("Board"),
    PRIORITY("Priority"),
    COLUMN("Column"),
}

internal fun Board.myPlateIdentity(fallbackWorkspaceId: Int?): MyPlateBoardIdentity =
    MyPlateBoardIdentity(workspaceId ?: fallbackWorkspaceId, id)
