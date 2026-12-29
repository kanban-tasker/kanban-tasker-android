package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class TaskCardPresentationPolicyTest {
    @Test
    fun `no priority cards omit the badge and priority announcement in every context`() {
        for (variant in TaskCardContextVariant.entries) {
            for (colorKey in listOf(null, "None", "none", "unrecognized")) {
                val presentation = present(task().copy(colorKey = colorKey, priority = "None"), variant)

                assertEquals(Priority.NONE, presentation.priority)
                assertNull(presentation.priorityBadgeLabel)
                assertFalse(presentation.accessibilityDescription(false).contains("priority"))
                assertEquals(task().title, presentation.title)
                assertEquals(TaskChecklistPresentation(2, 3), presentation.checklist)
                assertEquals(listOf("Release", "Android"), presentation.tags.allNames)
            }
        }
    }

    @Test
    fun `assigned priorities retain their badge and announcement in every context`() {
        for (variant in TaskCardContextVariant.entries) {
            for (priority in Priority.entries.filter { it != Priority.NONE }) {
                val presentation = present(task().copy(colorKey = priority.wireValue), variant)

                assertEquals(priority.wireValue, presentation.priorityBadgeLabel)
                assertTrue(presentation.accessibilityDescription(false).contains("priority"))
            }
        }
    }

    @Test
    fun `all day card preserves date and timed midnight still shows local evening`() {
        val due = task().copy(dueAt = InstantValue(Instant.parse("2026-09-05T00:00:00Z")))
        val options =
            TaskCardPresentationOptions(
                variant = TaskCardContextVariant.AGENDA,
                now = Instant.parse("2026-09-05T16:00:00Z"),
                zoneId = ZoneId.of("America/New_York"),
            )
        val allDay = TaskCardPresentationPolicy.present(due, options)
        val expectedDate = DateTimeFormatter.ofPattern("MMM d").format(LocalDate.of(2026, 9, 5))
        assertEquals("Due $expectedDate · All day", allDay.due?.label)
        assertFalse(allDay.due?.overdue == true)
        val timed = TaskCardPresentationPolicy.present(due.copy(startAt = due.dueAt), options)
        val expectedTimed = DateTimeFormatter.ofPattern("MMM d, h:mm a").format(LocalDateTime.of(2026, 9, 4, 20, 0))
        assertEquals("Due $expectedTimed", timed.due?.label)
        assertTrue(timed.due?.overdue == true)
    }

    @Test
    fun `board includes available description while agenda includes task context`() {
        val task = task()

        val board = present(task, TaskCardContextVariant.BOARD)
        val agenda = present(task, TaskCardContextVariant.AGENDA)

        assertEquals("Supporting detail", board.supportingDescription)
        assertTrue(board.contextMetadata.isEmpty())
        assertEquals("Supporting detail", agenda.supportingDescription)
        assertEquals(listOf("Engineering", "Delivery", "Doing"), agenda.contextMetadata)
    }

    @Test
    fun `due date is error state only while unfinished task is overdue`() {
        val overdue = present(task(), TaskCardContextVariant.AGENDA)
        val complete = present(task().copy(finishedAt = InstantValue(NOW.minusSeconds(30))), TaskCardContextVariant.AGENDA)

        assertTrue(overdue.due?.overdue == true)
        assertFalse(complete.due?.overdue == true)
        assertTrue(overdue.due?.label?.startsWith("Due ") == true)
    }

    @Test
    fun `presentation exposes priority checklist tags and actions to accessibility`() {
        val presentation = present(task(), TaskCardContextVariant.AGENDA)

        assertEquals(Priority.HIGH, presentation.priority)
        assertEquals(TaskChecklistPresentation(2, 3), presentation.checklist)
        val semantics = presentation.accessibilityDescription(actionsAvailable = true)
        assertTrue(semantics.contains("high priority"))
        assertTrue(semantics.contains("Checklist 2 of 3 complete"))
        assertTrue(semantics.contains("Tags: Release, Android"))
        assertTrue(semantics.contains("Actions available"))
    }

    private fun present(
        task: KanbanTask,
        variant: TaskCardContextVariant,
    ): TaskCardPresentation =
        TaskCardPresentationPolicy.present(
            task = task,
            options =
                TaskCardPresentationOptions(
                    variant = variant,
                    now = NOW,
                    zoneId = ZoneOffset.UTC,
                ),
        )

    private fun task(): KanbanTask =
        KanbanTask(
            id = 4,
            boardId = 3,
            title = "Ship Android redesign",
            description = "Supporting detail",
            category = "Doing",
            colorKey = "High",
            tags = "Release, Android",
            dueAt = InstantValue(NOW.minusSeconds(60)),
            checklistCount = 3,
            completedChecklistCount = 2,
            workspaceName = "Engineering",
            boardName = "Delivery",
            columnName = "Doing",
        )

    private companion object {
        val NOW: Instant = Instant.parse("2026-08-03T18:00:00Z")
    }
}
