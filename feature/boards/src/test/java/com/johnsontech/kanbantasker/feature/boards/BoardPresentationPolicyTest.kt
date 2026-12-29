package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class BoardPresentationPolicyTest {
    @Test
    fun `due ordering uses local day end without changing timed midnight or missing order`() {
        val due = InstantValue(Instant.parse("2026-09-05T00:00:00Z"))
        val allDay = task(1).copy(dueAt = due)
        val timedMidnight = task(2).copy(dueAt = due, startAt = due)
        val noon = task(3).copy(dueAt = InstantValue(Instant.parse("2026-09-05T12:00:00Z")))
        val missing = task(4)
        for (zone in listOf("UTC", "America/New_York", "Asia/Tokyo").map(ZoneId::of)) {
            val result =
                BoardPresentationPolicy.visibleTasks(
                    listOf(allDay, noon, timedMidnight, missing),
                    "",
                    false,
                    BoardTaskSort.DUE_DATE,
                    zone,
                )
            assertEquals(listOf(4, 2, 3, 1), result.map(KanbanTask::id))
            assertEquals(due, allDay.dueAt)
        }
    }

    @Test
    fun `search includes tag names`() {
        val task = task(1, tags = "Planning, Customer")

        val result = BoardPresentationPolicy.visibleTasks(listOf(task), "customer", false, BoardTaskSort.MANUAL)

        assertEquals(listOf(task), result)
    }

    @Test
    fun `column selection retains only selected ordered column`() {
        val first = column(1, "Open", 0)
        val second = column(2, "Doing", 1)

        assertEquals(listOf(second), BoardPresentationPolicy.visibleColumns(listOf(second, first), second.id))
        assertEquals(listOf(first, second), BoardPresentationPolicy.visibleColumns(listOf(second, first), null))
    }

    @Test
    fun `direct reorder requires complete manual unsearched view`() {
        assertTrue(BoardPresentationPolicy.canDirectReorder("", BoardTaskSort.MANUAL, showArchived = false))
        assertFalse(BoardPresentationPolicy.canDirectReorder("query", BoardTaskSort.MANUAL, showArchived = false))
        assertFalse(BoardPresentationPolicy.canDirectReorder("", BoardTaskSort.TITLE, showArchived = false))
        assertFalse(BoardPresentationPolicy.canDirectReorder("", BoardTaskSort.MANUAL, showArchived = true))
    }

    @Test
    fun `interaction order retains archived tasks in authoritative manual order`() {
        val archived = task(1).copy(positionKey = 2L, isArchived = true)
        val active = task(2).copy(positionKey = 1L)

        assertEquals(listOf(active, archived), BoardPresentationPolicy.authoritativeInteractionTasks(listOf(archived, active)))
    }

    @Test
    fun `authoritative active counts ignore search and archived display projections`() {
        val matching = task(1).copy(category = "Open")
        val filteredOut = task(2).copy(category = "Open", title = "Different")
        val archived = task(3).copy(category = "Open", isArchived = true)

        val display = BoardPresentationPolicy.visibleTasks(listOf(matching, filteredOut, archived), "Task 1", false, BoardTaskSort.MANUAL)
        val counts = BoardPresentationPolicy.authoritativeActiveTaskCounts(listOf(matching, filteredOut, archived))

        assertEquals(listOf(matching), display)
        assertEquals(2, counts["Open"])
    }

    private fun task(
        id: Int,
        tags: String? = null,
    ) = KanbanTask(id = id, boardId = 1, title = "Task $id", category = "Open", tags = tags)

    private fun column(
        id: Int,
        name: String,
        position: Int,
    ) = KanbanColumn(id = id, boardId = 1, columnName = name, position = position)
}
