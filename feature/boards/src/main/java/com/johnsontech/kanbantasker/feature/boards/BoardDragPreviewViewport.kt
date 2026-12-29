@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState

/** Temporary row measurement must not replace the saved viewport on cancellation. */
@Composable
internal fun BoardDragPreviewViewport(
    list: LazyListState,
    window: BoardTaskWindowState,
    preview: BoardDragPreview?,
) {
    val current by rememberUpdatedState(window)
    val anchor =
        remember(list, preview?.taskId) {
            preview?.let {
                PreviewViewportAnchor(
                    window.items.map { task -> task.id },
                    list.firstVisibleItemIndex,
                    list.firstVisibleItemScrollOffset,
                    it.scrollEpoch,
                )
            }
        }
    SideEffect {
        if (preview != null && preview.scrollEpoch != anchor?.scrollEpoch) anchor?.scrolled = true
        if (preview != null) {
            anchor?.topDropTask =
                preview.taskId.takeIf {
                    preview.insertionIndex == anchor.index && anchor.offset == 0
                }
        }
    }
    DisposableEffect(list, anchor) {
        onDispose {
            anchor?.restoreUnchanged(list, current)
        }
    }
}

private class PreviewViewportAnchor(
    val keys: List<Int>,
    val index: Int,
    val offset: Int,
    val scrollEpoch: Int,
) {
    var scrolled = false
    var topDropTask: Int? = null

    fun restoreUnchanged(
        list: LazyListState,
        window: BoardTaskWindowState,
    ) {
        if (scrolled || list.isScrollInProgress) return
        val currentKeys = window.items.map { it.id }
        if (currentKeys == keys) {
            list.requestScrollToItem(index, offset)
        } else {
            preserveCommittedTopSlot(list, currentKeys)
        }
    }

    private fun preserveCommittedTopSlot(
        list: LazyListState,
        currentKeys: List<Int>,
    ) {
        val dropped = topDropTask ?: return
        val destination = currentKeys.indexOf(dropped)
        if (destination < 0 || destination > index) return
        if (keys.filterNot { it == dropped } != currentKeys.filterNot { it == dropped }) return
        // A committed top-slot drop replaces the temporary gap. Stable-key anchoring
        // would otherwise keep the old first card at the top and hide the dropped card.
        list.requestScrollToItem(destination)
    }
}
