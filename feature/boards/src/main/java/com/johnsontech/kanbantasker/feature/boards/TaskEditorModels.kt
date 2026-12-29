package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelection
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.TagSelection
import com.johnsontech.kanbantasker.core.ui.BoardChoiceState
import java.time.LocalDate

enum class TaskEditorCatalogSheet { BOARD, CATEGORY, RECURRENCE }

data class TaskEditorCatalogState(
    val owner: CollectionOwner? = null,
    val selectedBoard: Board? = null,
    val binding: Long = 0,
    val categoryProof: ConfiguredColumnSelection? = null,
    val recurrenceProof: ConfiguredColumnSelection? = null,
    val tagProof: TagSelection? = null,
    val tagProofNames: List<String> = emptyList(),
    val selectionIntent: Long = 0,
    val loading: Boolean = false,
    val error: AppError? = null,
    val sheet: TaskEditorCatalogSheet? = null,
    val boards: BoardChoiceState = BoardChoiceState(),
    val columns: TaskEditorColumnWindowState = TaskEditorColumnWindowState(),
    val tags: TaskEditorTagWindowState = TaskEditorTagWindowState(),
)

sealed interface TaskEditorCatalogAction {
    data class Open(
        val sheet: TaskEditorCatalogSheet,
    ) : TaskEditorCatalogAction

    data object Close : TaskEditorCatalogAction

    data class Search(
        val query: String,
    ) : TaskEditorCatalogAction

    data class Continue(
        val preceding: Boolean,
    ) : TaskEditorCatalogAction

    data object Retry : TaskEditorCatalogAction

    data class Observe(
        val viewport: EditorCatalogViewport,
    ) : TaskEditorCatalogAction

    data class Pick(
        val id: Int?,
        val generation: Long,
        val publication: Long,
    ) : TaskEditorCatalogAction
}

sealed interface TaskEditorTagAction {
    data object Open : TaskEditorTagAction

    data object Close : TaskEditorTagAction

    data class Search(
        val query: String,
    ) : TaskEditorTagAction

    data class Continue(
        val preceding: Boolean,
    ) : TaskEditorTagAction

    data object Retry : TaskEditorTagAction

    data class Observe(
        val viewport: EditorCatalogViewport,
    ) : TaskEditorTagAction

    data class Pick(
        val id: Int,
        val generation: Long,
        val publication: Long,
    ) : TaskEditorTagAction

    data class Remove(
        val name: String,
        val binding: Long,
    ) : TaskEditorTagAction
}

data class TaskBoardOption(
    val id: Int,
    val name: String,
)

data class TaskColumnOption(
    val id: Int,
    val name: String,
)

enum class DownloadedAttachmentDisposition {
    OPEN,
    SHARE,
}

internal data class EditorSelectionOption<T>(
    val value: T,
    val label: String,
    val enabled: Boolean = true,
)

internal data class TaskEditorSelectionPresentation<T>(
    val label: String,
    val selectedText: String,
    val options: List<EditorSelectionOption<T>>,
    val isError: Boolean = false,
    val supportingText: String? = null,
    val enabled: Boolean = true,
)

enum class TaskRecurrenceKind(
    val wireValue: String,
    val label: String,
) {
    NONE("None", "Does not repeat"),
    DAILY("Daily", "Daily"),
    WEEKLY("Weekly", "Weekly"),
    MONTHLY("Monthly", "Monthly"),
    ;

    companion object {
        fun fromWire(value: String?): TaskRecurrenceKind =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) }
                ?: NONE
    }
}

enum class TaskReminderOption(
    val label: String,
    val minutes: Int?,
) {
    NONE("None", NO_REMINDER_MINUTES),
    AT_DUE_TIME("At due time", 0),
    FIVE_MINUTES("5 minutes before", 5),
    TEN_MINUTES("10 minutes before", 10),
    FIFTEEN_MINUTES("15 minutes before", 15),
    THIRTY_MINUTES("30 minutes before", 30),
    ONE_HOUR("1 hour before", 60),
    ONE_DAY("1 day before", 1_440),
    CUSTOM("Custom", null),
    ;

    companion object {
        fun fromMinutes(minutes: Int?): TaskReminderOption =
            entries.firstOrNull { it != CUSTOM && it.minutes == (minutes ?: NO_REMINDER_MINUTES) } ?: CUSTOM
    }
}

data class TaskReminderSelection(
    val option: TaskReminderOption = TaskReminderOption.NONE,
    val customMinutes: String = "",
) {
    val effectiveMinutes: Int
        get() =
            if (option == TaskReminderOption.CUSTOM) {
                customMinutes.toIntOrNull() ?: NO_REMINDER_MINUTES
            } else {
                requireNotNull(option.minutes)
            }

    val isValid: Boolean
        get() =
            option != TaskReminderOption.CUSTOM ||
                customMinutes.toIntOrNull() in MIN_CUSTOM_REMINDER_MINUTES..MAX_CUSTOM_REMINDER_MINUTES

    companion object {
        fun fromMinutes(minutes: Int?): TaskReminderSelection {
            val normalized = minutes ?: NO_REMINDER_MINUTES
            val option = TaskReminderOption.fromMinutes(normalized)
            return TaskReminderSelection(
                option = option,
                customMinutes = normalized.takeIf { option == TaskReminderOption.CUSTOM }?.toString().orEmpty(),
            )
        }
    }
}

data class TaskEditorDraftValues(
    val boardId: Int?,
    val title: String,
    val description: String,
    val category: String,
    val priority: Priority,
    val selectedTagNames: List<String>,
    val startAt: InstantValue?,
    val dueAt: InstantValue?,
    val dueIsAllDay: Boolean,
    val endAt: InstantValue?,
    val reminder: TaskReminderSelection,
    val recurrenceKind: TaskRecurrenceKind,
    val recurrenceBehavior: String,
    val recurrenceInterval: Int,
    val recurrenceTargetColumn: String?,
    val archived: Boolean,
)

internal fun TaskEditorUiState.currentDraftValues(): TaskEditorDraftValues =
    TaskEditorDraftValues(
        boardId = boardId,
        title = title,
        description = description,
        category = category,
        priority = priority,
        selectedTagNames = selectedTagNames,
        startAt = startAt,
        dueAt = dueAt,
        dueIsAllDay = dueIsAllDay,
        endAt = endAt,
        reminder = reminder,
        recurrenceKind = recurrenceKind,
        recurrenceBehavior = recurrenceBehavior,
        recurrenceInterval = recurrenceInterval,
        recurrenceTargetColumn = recurrenceTargetColumn,
        archived = archived,
    )

data class ChecklistOrderUiState(
    val visible: Boolean = false,
    val authoritativeIds: List<Int> = emptyList(),
    val draftIds: List<Int> = emptyList(),
    val saving: Boolean = false,
    val failureMessage: String? = null,
) {
    val dirty: Boolean get() = draftIds != authoritativeIds
    val canSave: Boolean get() = dirty && !saving && draftIds.isNotEmpty()

    fun move(
        stepId: Int,
        offset: Int,
    ): ChecklistOrderUiState {
        val from = draftIds.indexOf(stepId)
        val to = from + offset
        if (from < 0 || to !in draftIds.indices) return this
        val reordered = draftIds.toMutableList()
        val moved = reordered.removeAt(from)
        reordered.add(to, moved)
        return copy(draftIds = reordered, failureMessage = null)
    }

    companion object {
        fun open(orderedIds: List<Int>): ChecklistOrderUiState =
            ChecklistOrderUiState(
                visible = true,
                authoritativeIds = orderedIds,
                draftIds = orderedIds,
            )
    }
}

internal fun TaskEditorUiState.allDayDueDate(): LocalDate? = if (dueIsAllDay) dueAt?.toAllDayDate() else null

private fun InstantValue.toAllDayDate(): LocalDate = TaskDueDatePolicy.allDayDate(this)

internal const val DEFAULT_RECURRENCE_BEHAVIOR = "RegenerateOnComplete"
internal const val NO_REMINDER_MINUTES = -1
internal const val MIN_CUSTOM_REMINDER_MINUTES = 1
internal const val MAX_CUSTOM_REMINDER_MINUTES = 43_200
internal const val MIN_RECURRENCE_INTERVAL = 1
internal const val MAX_RECURRENCE_INTERVAL = 30
