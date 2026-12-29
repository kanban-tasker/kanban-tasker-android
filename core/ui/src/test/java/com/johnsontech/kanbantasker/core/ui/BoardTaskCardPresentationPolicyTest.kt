package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.TaskDueDate
import com.johnsontech.kanbantasker.core.model.TaskTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class BoardTaskCardPresentationPolicyTest {
    private val options =
        TaskCardPresentationOptions(
            TaskCardContextVariant.BOARD,
            tagCatalog = listOf(TaskTag(1, name = "Urgent", colorHex = "#112233")),
            now = Instant.parse("2026-10-01T12:00:00Z"),
            zoneId = ZoneId.of("America/New_York"),
        )

    @Test fun `summary card preserves the existing board design and authoritative counts`() {
        val full = task()
        val result = BoardTaskCardPresentationPolicy.present(summary(full), options)
        assertEquals(TaskCardPresentationPolicy.present(full, options).copy(supportingDescription = "bounded preview"), result)
        assertEquals("750/1000", result.checklist?.label)
        assertEquals("bounded preview", result.supportingDescription)
        assertEquals(listOf("Urgent"), result.tags.allNames)
        assertTrue(result.accessibilityDescription(true).contains("Checklist 750 of 1000 complete"))
    }

    @Test fun `summary cards share the full task priority badge policy`() {
        for (priority in Priority.entries) {
            val full = task().copy(colorKey = priority.wireValue)
            val result = BoardTaskCardPresentationPolicy.present(summary(full), options)

            assertEquals(TaskCardPresentationPolicy.present(full, options).copy(supportingDescription = "bounded preview"), result)
            if (priority == Priority.NONE) {
                assertNull(result.priorityBadgeLabel)
                assertFalse(result.accessibilityDescription(false).contains("priority"))
            } else {
                assertEquals(priority.wireValue, result.priorityBadgeLabel)
            }
        }
    }

    @Test fun `all day timed finished and archived dates retain existing zone and overdue semantics`() {
        for (full in dateCases()) {
            for (zone in listOf("UTC", "America/New_York", "Pacific/Auckland")) {
                val local = options.copy(zoneId = ZoneId.of(zone))
                val summary = summary(full)
                assertEquals(TaskDueDate.isAllDay(full), TaskDueDate.isAllDay(summary))
                assertEquals(TaskDueDate.calendarDate(full, local.zoneId), TaskDueDate.calendarDate(summary, local.zoneId))
                assertEquals(TaskDueDate.deadline(full, local.zoneId), TaskDueDate.deadline(summary, local.zoneId))
                assertEquals(
                    TaskCardPresentationPolicy.present(full, local).copy(supportingDescription = "bounded preview"),
                    BoardTaskCardPresentationPolicy.present(summary, local),
                )
            }
        }
    }

    @Test fun `empty checklist and due remain absent without interpreting preview as full steps`() {
        val result =
            BoardTaskCardPresentationPolicy.present(
                summary(task().copy(dueAt = null, checklistCount = 0, completedChecklistCount = 0)),
                options,
            )
        assertNull(result.due)
        assertNull(result.checklist)
    }

    private fun dateCases(): List<KanbanTask> =
        buildList {
            for (due in listOf(null, "2026-10-01T00:00:00Z", "2026-10-01T09:00:00Z")) {
                for (workBlock in listOf(false, true)) {
                    for (finished in listOf(false, true)) {
                        for (archived in listOf(false, true)) {
                            add(
                                task().copy(
                                    dueAt = due?.let { InstantValue(Instant.parse(it)) },
                                    startAt = if (workBlock) InstantValue(Instant.parse("2026-10-01T08:00:00Z")) else null,
                                    endAt = if (workBlock) InstantValue(Instant.parse("2026-10-01T10:00:00Z")) else null,
                                    finishedAt = if (finished) InstantValue(options.now) else null,
                                    isArchived = archived,
                                ),
                            )
                        }
                    }
                }
            }
        }

    private fun task() =
        KanbanTask(
            1,
            2,
            "Card",
            description = "Full text is not a board preview",
            category = "Review",
            colorKey = "High",
            tags = "Urgent",
            dueAt = InstantValue(Instant.parse("2026-10-01T00:00:00Z")),
            checklistCount = 1000,
            completedChecklistCount = 750,
        )

    private fun summary(task: KanbanTask) =
        BoardTaskSummary(
            task.id,
            task.boardId,
            task.title,
            "bounded preview",
            task.category,
            task.positionKey,
            task.colorKey.orEmpty(),
            task.tags.orEmpty(),
            task.isArchived,
            false,
            task.startAt,
            task.dueAt,
            task.endAt,
            task.finishedAt,
            task.effectiveChecklistCount,
            task.effectiveCompletedChecklistCount,
            1000,
            "None",
            emptyList(),
        )
}
