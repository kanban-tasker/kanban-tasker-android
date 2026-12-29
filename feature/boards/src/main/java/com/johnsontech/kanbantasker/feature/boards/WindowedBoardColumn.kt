@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.ui.BoardTaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions

/** The existing board card/header design, with typed bounded summaries instead of a partial BoardSnapshot. */
@Composable
@Suppress("LongParameterList")
internal fun WindowedBoardColumn(
    column: BoardColumnSummary,
    window: BoardTaskWindowState,
    listState: LazyListState,
    callbacks: BoardTaskWindowCallbacks,
    interactions: BoardTaskWindowInteractions,
    tagCatalog: List<TaskTag>,
    pending: Set<Int>,
    collapsed: Boolean,
    reorderEnabled: Boolean,
    onToggle: () -> Unit,
    onCreateTask: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onReorderTasks: () -> Unit,
    width: Dp = 320.dp,
    preview: BoardDragPreview? = null,
    onPlaceholderBounds: (Rect?) -> Unit = {},
) {
    Card(Modifier.width(width).fillMaxSize()) {
        Column(Modifier.padding(12.dp)) {
            BoardColumnHeader(
                column.column,
                column.taskCount,
                collapsed,
                onCreateTask,
                onToggle,
                onEdit,
                onDelete,
                reorderEnabled,
                onReorderTasks,
            )
            if (!collapsed) {
                WindowedColumnTasks(
                    window,
                    listState,
                    callbacks,
                    interactions,
                    tagCatalog,
                    pending,
                    reorderEnabled,
                    preview,
                    onPlaceholderBounds,
                )
            }
        }
    }
}

@Composable
@Suppress("LongParameterList")
internal fun WindowedColumnTasks(
    window: BoardTaskWindowState,
    list: LazyListState,
    callbacks: BoardTaskWindowCallbacks,
    interactions: BoardTaskWindowInteractions,
    tagCatalog: List<TaskTag>,
    pending: Set<Int>,
    reorderEnabled: Boolean,
    preview: BoardDragPreview? = null,
    onPlaceholderBounds: (Rect?) -> Unit = {},
) {
    val density = LocalDensity.current
    val gapPx = with(density) { 10.dp.toPx() }
    BoardDragPreviewViewport(list, window, preview)
    val extraSpace =
        if (preview?.insertionIndex == window.items.size) {
            with(density) { (preview.heightPx + gapPx).toDp() }
        } else {
            0.dp
        }
    BoardTaskWindowViewportEffect(window, list, callbacks, rememberPosition = preview == null)
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            ColumnEmptyMessage(window, preview, Modifier.align(Alignment.Center))
            LazyColumn(
                modifier = Modifier.fillMaxSize().onGloballyPositioned { callbacks.bounds(it.boundsInRoot()) },
                state = list,
                contentPadding = PaddingValues(bottom = extraSpace),
            ) {
                itemsIndexed(window.items, key = { _, task -> task.id }, contentType = { _, _ -> "board-card" }) { index, task ->
                    val targetLeading = if (preview?.insertionIndex == index) preview.heightPx + gapPx.toInt() else 0
                    // Animate the reserved space itself, not an outer row plus a jumping inner card.
                    // Ending a drag disposes the animation on the first committed frame.
                    val leading = if (preview == null) 0 else animateIntAsState(targetLeading, tween(140), label = "drag-slot").value
                    WindowedDraggableCard(
                        task,
                        interactions,
                        tagCatalog,
                        CardDragState(index, task.id in pending, reorderEnabled, preview?.taskId == task.id),
                        Modifier
                            .layout { measurable, constraints ->
                                val card = measurable.measure(constraints)
                                val height = if (preview?.sourceIndex == index) 0 else card.height + gapPx.toInt() + leading
                                layout(card.width, height) { card.placeRelative(0, leading) }
                            }.trackDragCardBounds(task.id, callbacks.cardBounds),
                    )
                }
            }
            ColumnDragPlaceholder(preview, list, window.items.isEmpty(), onPlaceholderBounds)
        }
        BoardTaskWindowFailure(window, callbacks.retry)
    }
}

@Composable
private fun ColumnEmptyMessage(
    window: BoardTaskWindowState,
    preview: BoardDragPreview?,
    modifier: Modifier,
) {
    if (window.items.isNotEmpty() || preview?.insertionIndex != null) return
    val message =
        when {
            window.error != null -> "Cards could not load."
            !window.loaded -> "Loading cards…"
            else -> "Drop tasks here"
        }
    Text(message, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ColumnDragPlaceholder(
    preview: BoardDragPreview?,
    list: LazyListState,
    empty: Boolean,
    onBounds: (Rect?) -> Unit,
) {
    if (preview?.insertionIndex == null) return
    val currentBounds by rememberUpdatedState(onBounds)
    DisposableEffect(preview.taskId) { onDispose { currentBounds(null) } }
    val visible = list.layoutInfo.visibleItemsInfo.map { VisibleBoardItem(it.index, it.offset, it.size) }
    val top = if (empty) 0f else preview.slotTop(visible)
    if (top != null) BoardDragPlaceholder(preview.heightPx, top, onBounds)
}

@Composable
private fun WindowedDraggableCard(
    task: BoardTaskSummary,
    interactions: BoardTaskWindowInteractions,
    tagCatalog: List<TaskTag>,
    dragState: CardDragState,
    modifier: Modifier,
) {
    val actions by rememberUpdatedState(interactions)
    val currentIndex by rememberUpdatedState(dragState.index)
    val currentTask by rememberUpdatedState(task)
    var origin by remember(task.id) { mutableStateOf(Offset.Zero) }
    val container = LocalPinnableContainer.current
    val pin = remember(task.id) { DragSourcePin() }
    DisposableEffect(pin) { onDispose { pin.release() } }
    val drag =
        if (dragState.enabled && !dragState.pending) {
            Modifier.pointerInput(task.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { pointer: Offset ->
                        pin.handle = container?.pin()
                        actions.dragStart(currentTask, currentIndex, origin + pointer)
                    },
                    onDragEnd = {
                        actions.dragEnd()
                        pin.release()
                    },
                    onDragCancel = {
                        actions.dragCancel()
                        pin.release()
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        actions.drag(amount)
                    },
                )
            }
        } else {
            Modifier
        }
    BoardTaskSummaryCard(
        task = task,
        modifier =
            modifier
                .onGloballyPositioned {
                    origin = it.positionInRoot()
                }.then(drag)
                .graphicsLayer {
                    alpha =
                        if (dragState.hidden) {
                            0f
                        } else if (dragState.pending) {
                            .62f
                        } else {
                            1f
                        }
                },
        actions =
            TaskSummaryCardActions(
                open = { actions.open(task.id) },
                openOverflow = { actions.moveSheet(task) },
                additionalAccessibilityActions = summaryMoveAccessibilityActions(task, interactions.moveSheet),
            ),
        options = TaskSummaryCardOptions(tagCatalog = tagCatalog),
    )
}

internal fun summaryMoveAccessibilityActions(
    task: BoardTaskSummary,
    showMove: (BoardTaskSummary) -> Unit,
): List<CustomAccessibilityAction> =
    listOf("Move to column", "Move before another task", "Move after another task").map { label ->
        CustomAccessibilityAction(label) {
            showMove(task)
            true
        }
    }

private data class CardDragState(
    val index: Int,
    val pending: Boolean,
    val enabled: Boolean,
    val hidden: Boolean = false,
)

private class DragSourcePin {
    var handle: PinnableContainer.PinnedHandle? = null

    fun release() {
        handle?.release()
        handle = null
    }
}
