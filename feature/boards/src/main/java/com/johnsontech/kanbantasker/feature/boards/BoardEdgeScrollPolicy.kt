package com.johnsontech.kanbantasker.feature.boards

/** A 48dp edge band at 360dp/second, consumed once per 16ms gesture tick. */
internal fun boardEdgeScrollDelta(
    point: Float,
    start: Float,
    end: Float,
    density: Float,
): Float {
    val band = minOf(48f * density, (end - start) / 2f)
    val step = 360f * density * .016f
    return when {
        point !in start..end -> 0f
        point < start + band -> -step
        point > end - band -> step
        else -> 0f
    }
}

/** Preserve the existing per-pointer-event vertical scroll and prepend anchoring behavior. */
internal fun boardVerticalDragDelta(
    point: Float,
    start: Float,
    end: Float,
): Float =
    when {
        point < start + 48f -> -18f
        point > end - 48f -> 18f
        else -> 0f
    }
