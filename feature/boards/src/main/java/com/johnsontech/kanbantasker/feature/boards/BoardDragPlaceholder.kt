@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun BoardDragPlaceholder(
    heightPx: Int,
    topPx: Float,
    onBounds: (Rect) -> Unit,
) {
    val height = with(LocalDensity.current) { heightPx.toDp() }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .offset { IntOffset(0, topPx.roundToInt()) }
            .background(MaterialTheme.colorScheme.primary.copy(alpha = .08f), shape)
            .border(2.dp, MaterialTheme.colorScheme.primary, shape)
            .onGloballyPositioned { onBounds(it.boundsInRoot()) }
            .clearAndSetSemantics { testTag = "board-drag-placeholder" },
    )
}
