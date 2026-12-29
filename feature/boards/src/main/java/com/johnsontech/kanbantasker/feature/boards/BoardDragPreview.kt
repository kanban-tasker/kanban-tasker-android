package com.johnsontech.kanbantasker.feature.boards

/** A visual slot in an unchanged lazy task window; never a persisted task or order. */
internal data class BoardDragPreview(
    val taskId: Int,
    val heightPx: Int,
    val sourceIndex: Int,
    val insertionIndex: Int?,
    val scrollEpoch: Int = 0,
) {
    fun rowOffset(
        index: Int,
        gapPx: Float,
    ): Float {
        if (index == sourceIndex) return 0f
        val extent = heightPx + gapPx
        val removal = if (sourceIndex >= 0 && index > sourceIndex) extent else 0f
        val insertion = if (insertionIndex != null && index >= insertionIndex) extent else 0f
        return insertion - removal
    }

    fun slotTop(items: List<VisibleBoardItem>): Float? {
        val target = insertionIndex ?: return null
        val next = items.firstOrNull { it.index == target }
        val previous = items.firstOrNull { it.index == target - 1 }
        val top = next?.offsetPx?.toFloat() ?: previous?.let { it.offsetPx + it.sizePx.toFloat() } ?: return null
        // Pickup can compose the slot before LazyColumn publishes its new measurement.
        // Remove only the source extent still present in that measurement. Once the
        // source row collapses to zero, this becomes a no-op rather than a second shift.
        val remainingSource = if (sourceIndex in 0 until target) items.firstOrNull { it.index == sourceIndex }?.sizePx ?: 0 else 0
        return top - remainingSource
    }
}
