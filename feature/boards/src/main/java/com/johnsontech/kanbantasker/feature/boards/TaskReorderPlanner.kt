package com.johnsontech.kanbantasker.feature.boards

data class PlannedTaskMove(
    val taskId: Int,
    val category: String,
    val beforeTaskId: Int?,
    val afterTaskId: Int?,
)

object TaskReorderPlanner {
    fun plan(
        authoritativeOrder: List<Int>,
        desiredOrder: List<Int>,
        category: String,
    ): List<PlannedTaskMove> {
        require(authoritativeOrder.size == authoritativeOrder.distinct().size) { "Authoritative task order contains duplicates." }
        require(desiredOrder.size == desiredOrder.distinct().size) { "Draft task order contains duplicates." }
        require(authoritativeOrder.toSet() == desiredOrder.toSet()) { "Task order must contain the same tasks." }
        if (authoritativeOrder == desiredOrder) return emptyList()

        val anchored = longestCommonSubsequence(authoritativeOrder, desiredOrder).toSet()
        val current = authoritativeOrder.toMutableList()
        val moves = mutableListOf<PlannedTaskMove>()
        desiredOrder.forEachIndexed { desiredIndex, taskId ->
            if (taskId in anchored) return@forEachIndexed
            current.remove(taskId)
            val previousDesiredId = desiredOrder.getOrNull(desiredIndex - 1)
            val nextAnchoredId =
                desiredOrder
                    .asSequence()
                    .drop(desiredIndex + 1)
                    .firstOrNull(anchored::contains)
            val insertionIndex =
                previousDesiredId
                    ?.let(current::indexOf)
                    ?.plus(1)
                    ?: nextAnchoredId?.let(current::indexOf)
                    ?: current.size
            current.add(insertionIndex, taskId)
            val currentIndex = current.indexOf(taskId)
            moves +=
                PlannedTaskMove(
                    taskId = taskId,
                    category = category,
                    beforeTaskId = current.getOrNull(currentIndex + 1),
                    afterTaskId = current.getOrNull(currentIndex - 1),
                )
        }
        check(current == desiredOrder) { "Task reorder planner did not reach the requested order." }
        return moves
    }
}

private fun longestCommonSubsequence(
    first: List<Int>,
    second: List<Int>,
): List<Int> {
    val lengths = Array(first.size + 1) { IntArray(second.size + 1) }
    for (firstIndex in first.indices.reversed()) {
        for (secondIndex in second.indices.reversed()) {
            lengths[firstIndex][secondIndex] =
                if (first[firstIndex] == second[secondIndex]) {
                    lengths[firstIndex + 1][secondIndex + 1] + 1
                } else {
                    maxOf(lengths[firstIndex + 1][secondIndex], lengths[firstIndex][secondIndex + 1])
                }
        }
    }
    return reconstructSubsequence(first, second, lengths)
}

private fun reconstructSubsequence(
    first: List<Int>,
    second: List<Int>,
    lengths: Array<IntArray>,
): List<Int> {
    val result = mutableListOf<Int>()
    var firstIndex = 0
    var secondIndex = 0
    while (firstIndex < first.size && secondIndex < second.size) {
        when {
            first[firstIndex] == second[secondIndex] -> {
                result += first[firstIndex]
                firstIndex++
                secondIndex++
            }
            lengths[firstIndex + 1][secondIndex] >= lengths[firstIndex][secondIndex + 1] -> firstIndex++
            else -> secondIndex++
        }
    }
    return result
}
