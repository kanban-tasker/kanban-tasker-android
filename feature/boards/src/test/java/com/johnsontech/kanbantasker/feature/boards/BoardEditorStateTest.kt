package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardEditorStateTest {
    @Test
    fun `board editor retains existing draft values`() {
        val board = Board(id = 7, name = "Roadmap", notes = "Launch work")

        val state = BoardEditorState.edit(board)

        assertTrue(state.visible)
        assertFalse(state.isCreate)
        assertEquals("Roadmap", state.name)
        assertEquals("Launch work", state.description)
    }

    @Test
    fun `column editor creates normalized column draft`() {
        val state =
            BoardColumnEditorState.create().copy(
                name = "  Review  ",
                wipLimit = "4",
                completed = true,
            )

        val column = state.toColumn(boardId = 12)

        assertEquals(0, column.id)
        assertEquals(12, column.boardId)
        assertEquals("Review", column.columnName)
        assertEquals(4, column.maxTaskLimit)
        assertTrue(column.isCompleted)
    }

    @Test
    fun `column edit retains persistence-only values`() {
        val original =
            KanbanColumn(
                id = 3,
                boardId = 9,
                columnName = "Open",
                position = 2,
                width = 330.0,
                colorHex = "#336699",
                isFuture = true,
            )

        val result = BoardColumnEditorState.edit(original).copy(name = "Next").toColumn(boardId = 9)

        assertEquals(2, result.position)
        assertEquals(330.0, result.width)
        assertEquals("#336699", result.colorHex)
        assertTrue(result.isFuture)
    }
}
