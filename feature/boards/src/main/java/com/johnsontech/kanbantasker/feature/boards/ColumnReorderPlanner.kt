package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardColumnPosition

/** Reorders a contiguous retained window by real neighbors, without replacing unseen headers. */
internal object ColumnReorderPlanner {
    fun plan(
        authoritative: List<Int>,
        desired: List<Int>,
    ): List<BoardColumnPosition>? {
        if (!valid(authoritative, desired)) return null
        val working = authoritative.toMutableList()
        val moves = mutableListOf<BoardColumnPosition>()
        desired.forEachIndexed { index, id ->
            if (working[index] != id) {
                working.remove(id)
                val before = working.getOrNull(index)
                val after = working.getOrNull(index - 1)
                moves += BoardColumnPosition(id, beforeColumnId = before, afterColumnId = after)
                working.add(index, id)
            }
        }
        return moves
    }

    private fun valid(
        authoritative: List<Int>,
        desired: List<Int>,
    ): Boolean =
        authoritative.size in 1..100 &&
            authoritative.all { it > 0 } &&
            authoritative.distinct().size == authoritative.size &&
            desired.size == authoritative.size &&
            desired.toSet() == authoritative.toSet()
}
