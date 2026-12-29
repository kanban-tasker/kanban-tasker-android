package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import kotlin.math.roundToInt

/** Observe the inner card, not the lazy row's animated leading reservation. */
@Composable
internal fun Modifier.trackDragCardBounds(
    taskId: Int,
    onBounds: (Int, Rect?) -> Unit,
): Modifier {
    val current by rememberUpdatedState(onBounds)
    DisposableEffect(taskId) { onDispose { current(taskId, null) } }
    return onGloballyPositioned { onBounds(taskId, it.boundsInRoot()) }
}

/** Stable task identities bridge authoritative neighbors and pending presentation overlays. */
internal fun visibleDragCards(
    rows: List<BoardTaskSummary>,
    visible: List<LazyListItemInfo>,
    cards: Map<Int, Rect>,
    viewport: Rect,
): List<VisibleBoardItem> =
    visible.mapNotNull { item ->
        val index = rows.indexOfFirst { it.id == item.key }
        val bounds = cards[item.key]
        if (index < 0 || bounds == null) {
            null
        } else {
            VisibleBoardItem(
                index,
                (bounds.top - viewport.top).roundToInt(),
                bounds.height.roundToInt().coerceAtLeast(1),
            )
        }
    }
