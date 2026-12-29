package com.johnsontech.kanbantasker.feature.boards

data class VisibleBoardItem(
    val index: Int,
    val offsetPx: Int,
    val sizePx: Int,
)

object BoardDropGeometry {
    fun insertionIndex(
        visibleItems: List<VisibleBoardItem>,
        pointerViewportY: Float,
        taskCount: Int,
    ): Int {
        if (taskCount == 0) return 0
        val visibleTasks = visibleItems.filter { it.index < taskCount }
        if (visibleTasks.isEmpty()) return 0
        val destination =
            visibleTasks
                .firstOrNull { item ->
                    pointerViewportY < item.offsetPx + item.sizePx / 2f
                }?.index ?: (visibleTasks.last().index + 1)
        return destination.coerceIn(0, taskCount)
    }
}
