package com.johnsontech.kanbantasker.feature.boards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class TaskReorderPlannerTest {
    @Test
    fun `rotation is expressed as one neighbor move`() {
        val moves = TaskReorderPlanner.plan(listOf(1, 2, 3), listOf(2, 3, 1), "Open")

        assertEquals(
            listOf(
                PlannedTaskMove(
                    taskId = 1,
                    category = "Open",
                    beforeTaskId = null,
                    afterTaskId = 3,
                ),
            ),
            moves,
        )
    }

    @Test
    fun `planned neighbors reach every five-task permutation`() {
        val authoritative = listOf(1, 2, 3, 4, 5)

        permutations(authoritative).forEach { desired ->
            val moves = TaskReorderPlanner.plan(authoritative, desired, "Open")
            val applied = applyMoves(authoritative, moves)

            assertEquals("Failed to reach $desired with $moves", desired, applied)
            moves.forEach { move ->
                assertFalse(move.beforeTaskId == move.taskId)
                assertFalse(move.afterTaskId == move.taskId)
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `planner rejects stale task sets`() {
        TaskReorderPlanner.plan(listOf(1, 2, 3), listOf(1, 2, 4), "Open")
    }

    @Test
    fun `all slice permutations preserve neighbors outside the retained window`() {
        val slice = (101..105).toList()
        val prefix = listOf(1, 2, 3)
        val suffix = listOf(201, 202, 203)
        permutations(slice).forEach { desired ->
            val moves = TaskReorderPlanner.plan(slice, desired, "Open")
            assertEquals(prefix + desired + suffix, applyMoves(prefix + slice + suffix, moves))
            assertFalse(moves.any { it.beforeTaskId == null && it.afterTaskId == null })
        }
    }
}

private fun applyMoves(
    initial: List<Int>,
    moves: List<PlannedTaskMove>,
): List<Int> =
    initial.toMutableList().apply {
        moves.forEach { move ->
            remove(move.taskId)
            val destination =
                move.afterTaskId?.let { indexOf(it) + 1 }
                    ?: move.beforeTaskId?.let(::indexOf)
                    ?: size
            add(destination, move.taskId)
        }
    }

private fun permutations(values: List<Int>): List<List<Int>> {
    if (values.size < 2) return listOf(values)
    return values.flatMapIndexed { index, value ->
        permutations(values.filterIndexed { candidateIndex, _ -> candidateIndex != index })
            .map { remainder -> listOf(value) + remainder }
    }
}
