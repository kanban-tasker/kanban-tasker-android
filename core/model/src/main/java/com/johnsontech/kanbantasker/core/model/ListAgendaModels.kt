package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

@Serializable
data class TaskList(
    val id: Int,
    val workspaceId: Int? = null,
    val name: String,
    val notes: String? = null,
    val colorHex: String = "#0C66E4",
    val iconKey: String = "list.bullet",
    val sortOrder: Int = 0,
    val createdAt: InstantValue? = null,
    val updatedAt: InstantValue? = null,
    val archivedAt: InstantValue? = null,
    val items: List<TaskListItem> = emptyList(),
)

@Serializable
data class TaskListItem(
    val id: Int,
    val listId: Int,
    val title: String,
    val notes: String? = null,
    val tags: String? = null,
    val isCompleted: Boolean = false,
    val sortOrder: Int = 0,
    val dueAt: InstantValue? = null,
    val completedAt: InstantValue? = null,
    val createdAt: InstantValue? = null,
    val updatedAt: InstantValue? = null,
    val archivedAt: InstantValue? = null,
    val recurrenceKind: String = "None",
    val recurrenceInterval: Int = 1,
    val recurrenceSourceItemId: Int? = null,
    val workspaceId: Int? = null,
    val workspaceName: String? = null,
    val listName: String? = null,
    val tagDisplay: List<TagDisplay>? = null,
)

@Serializable
data class TaskListDraft(
    val id: Int = 0,
    val name: String,
    val notes: String? = null,
    val colorHex: String = "#0C66E4",
    val iconKey: String = "list.bullet",
    val sortOrder: Int = 0,
)

@Serializable
data class TaskListItemDraft(
    val id: Int = 0,
    val listId: Int,
    val title: String,
    val notes: String? = null,
    val tags: String? = null,
    val isCompleted: Boolean = false,
    val sortOrder: Int = 0,
    val dueAt: InstantValue? = null,
    val recurrenceKind: String = "None",
    val recurrenceInterval: Int = 1,
)

enum class AgendaScope { CURRENT, ALL }

data class AgendaQuery(
    val scope: AgendaScope = AgendaScope.CURRENT,
    val workspaceId: Int? = null,
    val boardId: Int? = null,
    val date: InstantValue? = null,
    val from: InstantValue? = null,
    val to: InstantValue? = null,
    val query: String? = null,
    val priority: String? = null,
    val columnName: String? = null,
    val tag: String? = null,
    val displayMode: ScheduleDisplayMode = ScheduleDisplayMode.ALL,
    val includeArchived: Boolean = false,
    val excludeCompleted: Boolean = false,
    val timeZoneId: String? = null,
)

enum class ScheduleDisplayMode(
    val wireValue: String,
) {
    DUE_TASKS("DueTasks"),
    STARTS("Starts"),
    WORK_BLOCKS("WorkBlocks"),
    ALL("All"),
}

enum class ScheduleOccurrenceKind {
    DUE,
    START,
    WORK_BLOCK,
    ;

    companion object {
        fun fromWireValue(value: String): ScheduleOccurrenceKind =
            when (value.lowercase()) {
                "due", "0" -> DUE
                "start", "1" -> START
                "workblock", "work_block", "2" -> WORK_BLOCK
                else -> DUE
            }
    }
}

@Serializable
data class TodayAgenda(
    val dueToday: List<KanbanTask> = emptyList(),
    val overdue: List<KanbanTask> = emptyList(),
    val upcoming: List<KanbanTask> = emptyList(),
    val highPriority: List<KanbanTask> = emptyList(),
    val listItemsDueToday: List<TaskListItem> = emptyList(),
)

@Serializable
data class MyPlateAgenda(
    val tasks: List<KanbanTask> = emptyList(),
    val boards: List<Board> = emptyList(),
)

@Serializable
data class CalendarAgenda(
    val tasks: List<KanbanTask> = emptyList(),
)

data class ScheduleAgenda(
    val from: InstantValue,
    val to: InstantValue,
    val occurrences: List<ScheduleOccurrence> = emptyList(),
)

data class ScheduleOccurrence(
    val id: String,
    val sourceType: String = "Task",
    val taskId: Int,
    val boardId: Int,
    val workspaceId: Int,
    val title: String,
    val descriptionPreview: String = "",
    val workspaceName: String = "",
    val boardName: String = "",
    val columnName: String = "",
    val tags: String = "",
    val priority: String = "None",
    val colorKey: String = "None",
    val kind: ScheduleOccurrenceKind,
    val startsAt: InstantValue,
    val endsAt: InstantValue,
    val taskStartAt: InstantValue? = null,
    val taskDueAt: InstantValue? = null,
    val taskEndAt: InstantValue? = null,
    val isAllDay: Boolean = false,
    val isCompleted: Boolean = false,
    val isArchived: Boolean = false,
    val isOverdue: Boolean = false,
    val isRecurring: Boolean = false,
    val recurrenceKind: String = "None",
    val recurrenceInterval: Int = 1,
    val sourceTaskId: Int? = null,
    val tagDisplay: List<TagDisplay>? = null,
)
