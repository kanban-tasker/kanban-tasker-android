package com.johnsontech.kanbantasker.feature.boards

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

internal class TaskEditorDraftController(
    private val store: TaskEditorStateStore,
    private val locationController: TaskEditorLocationController,
) {
    fun handle(action: TaskEditorAction.Details) {
        if (handleLocation(action)) return
        if (handleTag(action)) return
        when (action) {
            is TaskEditorAction.ChangeTitle -> update { copy(title = action.value) }
            is TaskEditorAction.ChangeDescription -> update { copy(description = action.value) }
            is TaskEditorAction.SelectCategory -> update { copy(category = action.option.name) }
            is TaskEditorAction.SelectPriority -> update { copy(priority = action.value) }
            is TaskEditorAction.ChangeArchived -> update { copy(archived = action.value) }
            else -> Unit
        }
    }

    fun handle(action: TaskEditorAction.Schedule) {
        if (handleAllDay(action)) return
        if (updateDate(action)) return
        when (action) {
            is TaskEditorAction.SelectReminder -> selectReminder(action.option)
            is TaskEditorAction.ChangeCustomReminderMinutes ->
                update {
                    copy(
                        reminder =
                            reminder.copy(
                                option = TaskReminderOption.CUSTOM,
                                customMinutes = action.value.filter(Char::isDigit).take(5),
                            ),
                    )
                }
            is TaskEditorAction.SelectRecurrenceKind -> update { copy(recurrenceKind = action.value) }
            is TaskEditorAction.ChangeRecurrenceInterval ->
                update {
                    copy(recurrenceInterval = action.value.coerceIn(MIN_RECURRENCE_INTERVAL, MAX_RECURRENCE_INTERVAL))
                }
            is TaskEditorAction.ChangeRecurrenceTargetColumn ->
                update { copy(recurrenceTargetColumn = action.option?.name) }
            else -> Unit
        }
    }

    private fun handleLocation(action: TaskEditorAction.Details): Boolean {
        if (action is TaskEditorAction.SelectBoard && store.value.catalogs.owner != null) return true
        when (action) {
            is TaskEditorAction.SelectBoard -> locationController.selectBoard(action.option)
            TaskEditorAction.RetryLocation -> locationController.retry()
            else -> return false
        }
        return true
    }

    private fun handleTag(action: TaskEditorAction.Details): Boolean {
        when (action) {
            is TaskEditorAction.ChangeTags ->
                update { copy(selectedTagNames = TaskEditorTagSelectionPolicy.fromLegacyValue(action.value)) }
            TaskEditorAction.ShowTagSelector -> update { copy(tagSelectorOpen = true, tagQuery = "") }
            TaskEditorAction.HideTagSelector -> update { copy(tagSelectorOpen = false, tagQuery = "") }
            is TaskEditorAction.ChangeTagQuery -> update { copy(tagQuery = action.value) }
            is TaskEditorAction.ToggleTagSelection ->
                update { copy(selectedTagNames = TaskEditorTagSelectionPolicy.toggle(selectedTagNames, action.name)) }
            is TaskEditorAction.RemoveTag ->
                update { copy(selectedTagNames = TaskEditorTagSelectionPolicy.remove(selectedTagNames, action.name)) }
            else -> return false
        }
        return true
    }

    private fun handleAllDay(action: TaskEditorAction.Schedule): Boolean {
        when (action) {
            is TaskEditorAction.ChangeDueAllDay -> changeDueAllDay(action.value)
            is TaskEditorAction.ChangeAllDayDueDate ->
                update {
                    copy(dueAt = action.value?.let(TaskDueDatePolicy::allDayInstant), reminder = reminderFor(action.value))
                }
            TaskEditorAction.ConfirmDueAllDay -> enableAllDay(clearWorkBlock = true)
            TaskEditorAction.CancelDueAllDay -> update { copy(allDayWorkBlockConfirmationVisible = false) }
            else -> return false
        }
        return true
    }

    private fun changeDueAllDay(enabled: Boolean) {
        if (!enabled) {
            update {
                val date = dueAt?.let(TaskDueDatePolicy::allDayDate) ?: LocalDate.now()
                copy(
                    dueIsAllDay = false,
                    dueAt = TaskDueDatePolicy.timedInstant(date, LocalTime.of(DEFAULT_TIMED_DUE_HOUR, 0), ZoneId.systemDefault()),
                )
            }
            return
        }
        if (store.value.startAt != null || store.value.endAt != null) {
            update { copy(allDayWorkBlockConfirmationVisible = true) }
        } else {
            enableAllDay(clearWorkBlock = false)
        }
    }

    private fun enableAllDay(clearWorkBlock: Boolean) {
        update {
            val date =
                dueAt?.let { value ->
                    if (dueIsAllDay) {
                        TaskDueDatePolicy.allDayDate(value)
                    } else {
                        TaskDueDatePolicy.localDate(value, ZoneId.systemDefault())
                    }
                } ?: LocalDate.now()
            copy(
                dueIsAllDay = true,
                dueAt = TaskDueDatePolicy.allDayInstant(date),
                startAt = if (clearWorkBlock) null else startAt,
                endAt = if (clearWorkBlock) null else endAt,
                allDayWorkBlockConfirmationVisible = false,
            )
        }
    }

    private fun TaskEditorUiState.reminderFor(date: LocalDate?): TaskReminderSelection =
        reminder.takeIf { date != null } ?: TaskReminderSelection()

    private fun selectReminder(option: TaskReminderOption) {
        update {
            val custom = reminder.customMinutes.takeIf { option == TaskReminderOption.CUSTOM }.orEmpty()
            copy(reminder = TaskReminderSelection(option, custom))
        }
    }

    private fun updateDate(action: TaskEditorAction.Schedule): Boolean {
        when (action) {
            is TaskEditorAction.ChangeStart -> update { copy(startAt = action.value) }
            is TaskEditorAction.ChangeDue -> update { copy(dueAt = action.value, dueIsAllDay = false) }
            is TaskEditorAction.ChangeEnd -> update { copy(endAt = action.value) }
            else -> return false
        }
        return true
    }

    private fun update(transform: TaskEditorUiState.() -> TaskEditorUiState) {
        store.update(transform)
    }

    private companion object {
        const val DEFAULT_TIMED_DUE_HOUR = 9
    }
}
