package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.KanbanTask
import org.junit.Assert.assertEquals
import org.junit.Test

class BoardMoveCalculatorTest {
    private val first = KanbanTask(id = 1, boardId = 1, title = "First", category = "Doing")
    private val second = KanbanTask(id = 2, boardId = 1, title = "Second", category = "Doing")

    @Test
    fun `neighbor request at top sends only before id`() {
        val request = BoardMoveCalculator.request(3, "Doing", listOf(first, second), 0, "move-1")
        assertEquals(1, request.beforeTaskId)
        assertEquals(null, request.afterTaskId)
    }

    @Test
    fun `neighbor request between tasks sends both neighbors`() {
        val request = BoardMoveCalculator.request(3, "Doing", listOf(first, second), 1, "move-1")
        assertEquals(2, request.beforeTaskId)
        assertEquals(1, request.afterTaskId)
    }

    @Test
    fun `moving within same column excludes moving task from neighbors`() {
        val request = BoardMoveCalculator.request(1, "Doing", listOf(first, second), 1, "move-1")
        assertEquals(2, request.beforeTaskId)
        assertEquals(null, request.afterTaskId)
    }

    @Test
    fun `same column downward drop adjusts index after removing moving task`() {
        val third = KanbanTask(id = 3, boardId = 1, title = "Third", category = "Doing")

        val request = BoardMoveCalculator.request(1, "Doing", listOf(first, second, third), 2, "move-1")

        assertEquals(3, request.beforeTaskId)
        assertEquals(2, request.afterTaskId)
    }
}
