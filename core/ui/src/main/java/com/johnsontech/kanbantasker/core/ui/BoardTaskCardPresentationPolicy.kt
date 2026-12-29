package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.TaskDueDate
import java.time.format.DateTimeFormatter

/** Reuses the board card presentation without disguising a display summary as an editable task. */
object BoardTaskCardPresentationPolicy {
    fun present(
        task: BoardTaskSummary,
        options: TaskCardPresentationOptions = TaskCardPresentationOptions(TaskCardContextVariant.BOARD),
    ): TaskCardPresentation {
        require(options.variant == TaskCardContextVariant.BOARD)
        val priority = Priority.from(task.colorKey)
        return TaskCardPresentation(
            title = task.title,
            supportingDescription = task.descriptionPreview.takeIf { it.isNotBlank() },
            priority = priority,
            priorityLabel = priority.wireValue,
            contextMetadata = emptyList(),
            due = duePresentation(task, options),
            checklist = if (task.stepCount > 0) TaskChecklistPresentation(task.completedStepCount, task.stepCount) else null,
            tags =
                TaskTagPresentationResolver.resolve(
                    task.tags,
                    options.tagCatalog,
                    options.useCatalogTagColors,
                    display = task.tagDisplay,
                ),
        )
    }

    private fun duePresentation(
        task: BoardTaskSummary,
        options: TaskCardPresentationOptions,
    ): TaskDuePresentation? {
        val dueAt = task.dueAt?.value ?: return null
        val formatted =
            if (TaskDueDate.isAllDay(task)) {
                val date = TaskDueDate.calendarDate(task, options.zoneId) ?: return null
                "${DATE_FORMATTER.format(date)} · All day"
            } else {
                DUE_FORMATTER.withZone(options.zoneId).format(dueAt)
            }
        return TaskDuePresentation("Due $formatted", TaskDueDate.isOverdue(task, options.now, options.zoneId))
    }

    private val DUE_FORMATTER = DateTimeFormatter.ofPattern("MMM d, h:mm a")
    private val DATE_FORMATTER = DateTimeFormatter.ofPattern("MMM d")
}
