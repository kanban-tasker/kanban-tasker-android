package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.Priority
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardsLibraryPresentationPolicyTest {
    @Test
    fun `requested visible board remains selected`() {
        val first = board(1)
        val second = board(2)

        val selected = BoardsLibraryPresentationPolicy.selectedBoard(listOf(first, second), second.id)

        assertEquals(second, selected)
    }

    @Test
    fun `selection falls back to first visible board`() {
        val first = board(1)

        assertEquals(first, BoardsLibraryPresentationPolicy.selectedBoard(listOf(first), requestedBoardId = 99))
        assertNull(BoardsLibraryPresentationPolicy.selectedBoard(emptyList(), requestedBoardId = 99))
    }

    @Test
    fun `summary uses only already loaded board tasks`() {
        val board =
            board(1).copy(
                tasks =
                    listOf(
                        task(1, Priority.HIGH),
                        task(2, Priority.MEDIUM),
                        task(3, Priority.HIGH, archived = true),
                        task(4, Priority.CRITICAL),
                    ),
            )

        val summary = requireNotNull(BoardsLibraryPresentationPolicy.summaryIfAvailable(board))

        assertEquals(3, summary.activeTaskCount)
        assertEquals(1, summary.archivedTaskCount)
        assertEquals(2, summary.highPriorityTaskCount)
    }

    @Test
    fun `empty library projection does not claim zero task metrics`() {
        assertNull(BoardsLibraryPresentationPolicy.summaryIfAvailable(board(1)))
    }

    private fun board(id: Int) = Board(id = id, name = "Board $id")

    private fun task(
        id: Int,
        priority: Priority,
        archived: Boolean = false,
    ) = KanbanTask(
        id = id,
        boardId = 1,
        title = "Task $id",
        category = "Open",
        priority = priority.wireValue,
        isArchived = archived,
    )
}
