package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable
import java.util.UUID

enum class Priority(
    val wireValue: String,
    val rank: Int,
) {
    CRITICAL("Critical", 0),
    HIGH("High", 1),
    MEDIUM("Medium", 2),
    LOW("Low", 3),
    NONE("None", 4),
    ;

    val isHighAttention: Boolean
        get() = this == CRITICAL || this == HIGH

    companion object {
        fun from(value: String?): Priority =
            entries.firstOrNull {
                it.wireValue.equals(value, ignoreCase = true)
            } ?: NONE
    }
}

@Serializable
data class Board(
    val id: Int,
    val workspaceId: Int? = null,
    val workspaceName: String? = null,
    val name: String,
    val notes: String? = null,
    val description: String? = null,
    val createdAt: InstantValue? = null,
    val archivedAt: InstantValue? = null,
    val tasks: List<KanbanTask> = emptyList(),
)

@Serializable
data class KanbanColumn(
    val id: Int,
    val boardId: Int,
    val columnName: String,
    val position: Int,
    val maxTaskLimit: Int = 0,
    val width: Double? = null,
    val colorHex: String? = null,
    val isArchive: Boolean = false,
    val isCompleted: Boolean = false,
    val isFuture: Boolean = false,
)

@Serializable
data class KanbanTask(
    val id: Int,
    val boardId: Int,
    val title: String,
    val description: String? = null,
    val category: String,
    val positionKey: Long = 0,
    val priority: String? = null,
    val colorKey: String? = null,
    val tags: String? = null,
    val startAt: InstantValue? = null,
    val dueAt: InstantValue? = null,
    val endAt: InstantValue? = null,
    val finishedAt: InstantValue? = null,
    val archivedAt: InstantValue? = null,
    val reminderTime: String? = null,
    val reminderOffsetMinutes: Int? = null,
    val recurrenceKind: String? = null,
    val recurrenceBehavior: String? = null,
    val recurrenceInterval: Int? = null,
    val recurrenceTargetColumn: String? = null,
    val recurrenceSourceTaskId: Int? = null,
    val isArchived: Boolean = false,
    val steps: List<TaskStep> = emptyList(),
    val checklistCount: Int? = null,
    val completedChecklistCount: Int? = null,
    val workspaceId: Int? = null,
    val workspaceName: String? = null,
    val boardName: String? = null,
    val columnName: String? = null,
    val activityEntries: List<TaskActivityEntry> = emptyList(),
    val updatedAt: String? = null,
    val tagDisplay: List<TagDisplay>? = null,
) {
    val effectivePriority: Priority get() = Priority.from(colorKey ?: priority)
    val tagList: List<String> get() =
        tags
            .orEmpty()
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
    val effectiveChecklistCount: Int get() = checklistCount ?: steps.size
    val effectiveCompletedChecklistCount: Int get() =
        (completedChecklistCount ?: steps.count(TaskStep::isComplete)).coerceIn(0, effectiveChecklistCount)
}

@Serializable
data class TaskDraft(
    val id: Int = 0,
    val boardId: Int,
    val title: String,
    val description: String? = null,
    val category: String,
    val positionKey: Long = 0,
    val priority: String = Priority.NONE.wireValue,
    val colorKey: String = Priority.NONE.wireValue,
    val tags: String = "",
    val startAt: InstantValue? = null,
    val dueAt: InstantValue? = null,
    val endAt: InstantValue? = null,
    val finishedAt: InstantValue? = null,
    val archivedAt: InstantValue? = null,
    val reminderOffsetMinutes: Int = -1,
    val recurrenceKind: String? = null,
    val recurrenceBehavior: String? = null,
    val recurrenceInterval: Int? = null,
    val recurrenceTargetColumn: String? = null,
    val recurrenceSourceTaskId: Int? = null,
    val isArchived: Boolean = false,
    val updatedAt: String? = null,
)

@Serializable
data class TaskStep(
    val id: Int,
    val taskId: Int,
    val title: String,
    val isComplete: Boolean,
    val position: Int,
    val completedAt: InstantValue? = null,
)

@Serializable
data class TaskTag(
    val id: Int,
    val workspaceId: Int? = null,
    val name: String,
    val normalizedName: String? = null,
    val colorHex: String,
    val createdAt: InstantValue? = null,
    val updatedAt: InstantValue? = null,
)

data class TaskTagDraft(
    val id: Int = 0,
    val name: String,
    val colorHex: String,
)

@Serializable
data class TaskActivityEntry(
    val id: Int,
    val taskId: Int,
    val authorUserProfileId: Int? = null,
    val authorDisplayName: String,
    val body: String,
    val createdAt: InstantValue,
    val updatedAt: InstantValue? = null,
    val deletedAt: InstantValue? = null,
)

@Serializable
data class MoveTaskRequest(
    val category: String,
    val beforeTaskId: Int? = null,
    val afterTaskId: Int? = null,
    val clientMoveId: String = UUID.randomUUID().toString(),
)

@Serializable
data class TaskOrder(
    val id: Int,
    val category: String,
    val positionKey: Long,
)

@Serializable
data class MoveTaskResult(
    val task: KanbanTask,
    val affectedTasks: List<TaskOrder>,
    val clientMoveId: String,
    val collectionVersion: String? = null,
    val requiresColumnRefresh: Boolean = false,
)

@Serializable
data class BoardSnapshot(
    val board: Board,
    val columns: List<KanbanColumn>,
    val tasks: List<KanbanTask>,
    val tags: List<TaskTag>,
)
