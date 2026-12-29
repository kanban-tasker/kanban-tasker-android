package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.TaskDueDate
import com.johnsontech.kanbantasker.core.model.TaskTag
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class TaskCardContextVariant(
    val showsDescription: Boolean,
    val showsWorkspace: Boolean,
    val showsBoard: Boolean,
    val showsColumn: Boolean,
) {
    BOARD(true, false, false, false),
    AGENDA(true, true, true, true),
    MY_PLATE(true, true, true, true),
    SEARCH(true, true, true, true),
}

data class TaskDuePresentation(
    val label: String,
    val overdue: Boolean,
)

data class TaskChecklistPresentation(
    val completed: Int,
    val total: Int,
) {
    val label: String get() = "$completed/$total"
}

data class TaskCardPresentation(
    val title: String,
    val supportingDescription: String?,
    val priority: Priority,
    val priorityLabel: String,
    val contextMetadata: List<String>,
    val due: TaskDuePresentation?,
    val checklist: TaskChecklistPresentation?,
    val tags: TaskTagsPresentation,
    val descriptionLines: Int = 1,
) {
    val priorityBadgeLabel: String? get() = priorityLabel.takeUnless { priority == Priority.NONE }

    fun accessibilityDescription(actionsAvailable: Boolean): String =
        buildList {
            add(title)
            priorityBadgeLabel?.let { add("${it.lowercase(Locale.ROOT)} priority") }
            contextMetadata.takeIf { it.isNotEmpty() }?.joinToString(", ")?.let(::add)
            due?.let { add(if (it.overdue) "Overdue ${it.label}" else it.label) }
            checklist?.let { add("Checklist ${it.completed} of ${it.total} complete") }
            tags.allNames
                .takeIf { it.isNotEmpty() }
                ?.joinToString(", ", prefix = "Tags: ")
                ?.let(::add)
            if (actionsAvailable) add("Actions available")
        }.joinToString(". ")
}

data class TaskCardPresentationOptions(
    val variant: TaskCardContextVariant,
    val tagCatalog: List<TaskTag> = emptyList(),
    val useCatalogTagColors: Boolean = true,
    val now: Instant = Instant.now(),
    val zoneId: ZoneId = ZoneId.systemDefault(),
)

object TaskCardPresentationPolicy {
    fun present(
        task: KanbanTask,
        variant: TaskCardContextVariant,
        tagCatalog: List<TaskTag> = emptyList(),
        useCatalogTagColors: Boolean = true,
    ): TaskCardPresentation =
        present(
            task,
            TaskCardPresentationOptions(
                variant = variant,
                tagCatalog = tagCatalog,
                useCatalogTagColors = useCatalogTagColors,
            ),
        )

    fun present(
        task: KanbanTask,
        options: TaskCardPresentationOptions,
    ): TaskCardPresentation {
        val priority = task.effectivePriority
        return TaskCardPresentation(
            title = task.title,
            supportingDescription = task.description?.takeIf { options.variant.showsDescription && it.isNotBlank() },
            priority = priority,
            priorityLabel = priority.wireValue,
            contextMetadata = contextMetadata(task, options.variant),
            due = duePresentation(task, options.now, options.zoneId),
            checklist = checklistPresentation(task),
            tags =
                TaskTagPresentationResolver.resolve(
                    task.tags,
                    options.tagCatalog,
                    options.useCatalogTagColors,
                    display = task.tagDisplay,
                ),
        )
    }

    private fun contextMetadata(
        task: KanbanTask,
        variant: TaskCardContextVariant,
    ): List<String> =
        buildList {
            if (variant.showsWorkspace) task.workspaceName?.takeIf(String::isNotBlank)?.let(::add)
            if (variant.showsBoard) task.boardName?.takeIf(String::isNotBlank)?.let(::add)
            if (variant.showsColumn) task.columnName?.takeIf(String::isNotBlank)?.let(::add)
        }.distinct()

    private fun duePresentation(
        task: KanbanTask,
        now: Instant,
        zoneId: ZoneId,
    ): TaskDuePresentation? {
        val dueAt = task.dueAt?.value ?: return null
        val formatted =
            if (TaskDueDate.isAllDay(task)) {
                val date = TaskDueDate.calendarDate(task, zoneId) ?: return null
                "${DATE_FORMATTER.format(date)} · All day"
            } else {
                DUE_FORMATTER.withZone(zoneId).format(dueAt)
            }
        val overdue = TaskDueDate.isOverdue(task, now, zoneId)
        return TaskDuePresentation(label = "Due $formatted", overdue = overdue)
    }

    private fun checklistPresentation(task: KanbanTask): TaskChecklistPresentation? {
        if (task.effectiveChecklistCount <= 0) return null
        return TaskChecklistPresentation(
            completed = task.effectiveCompletedChecklistCount,
            total = task.effectiveChecklistCount,
        )
    }

    private val DUE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, h:mm a")
    private val DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d")
}
