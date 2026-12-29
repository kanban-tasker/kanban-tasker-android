package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.TaskOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class BoardMoveReconcilerTest {
    @Test
    fun `older response does not overwrite a task owned by a newer move`() {
        val protected = task(2, "Done", 900)
        val result =
            MoveTaskResult(
                task = task(1, "Doing", 100),
                affectedTasks = listOf(TaskOrder(2, "Doing", 200)),
                clientMoveId = "older",
            )

        val reconciled =
            BoardMoveReconciler.success(
                tasks = listOf(task(1, "To Do", 10), protected),
                result = result,
                protectedTaskIds = setOf(2),
            )

        assertEquals(protected, reconciled.first { it.id == 2 })
    }

    @Test
    fun `rollback restores only the failed task`() {
        val newerMove = task(2, "Done", 900)
        val original = task(1, "To Do", 10)

        val rolledBack =
            BoardMoveReconciler.rollback(
                tasks = listOf(task(1, "Doing", 100), newerMove),
                originalTask = original,
            )

        assertEquals(original, rolledBack.first { it.id == 1 })
        assertEquals(newerMove, rolledBack.first { it.id == 2 })
    }

    private fun task(
        id: Int,
        category: String,
        position: Long,
    ) = KanbanTask(
        id = id,
        boardId = 1,
        title = "Task $id",
        category = category,
        positionKey = position,
    )
}
