package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowSizePolicy
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowWidthClass

internal object BoardLayoutPolicy {
    fun resolve(
        preference: BoardLayout?,
        width: Dp,
    ): BoardLayout = preference ?: if (isNarrow(width)) BoardLayout.LIST else BoardLayout.BOARD

    fun columnWidth(width: Dp): Dp =
        if (isNarrow(width)) {
            // Leave a visible hint of the next column without clipping this one.
            (width - 48.dp).coerceAtLeast(1.dp)
        } else {
            maxOf(320.dp, width / (BoardTaskWindows.MAX_COLUMNS - 1) - 16.dp)
        }

    private fun isNarrow(width: Dp): Boolean = AdaptiveWindowSizePolicy.widthClass(width) == AdaptiveWindowWidthClass.COMPACT
}
