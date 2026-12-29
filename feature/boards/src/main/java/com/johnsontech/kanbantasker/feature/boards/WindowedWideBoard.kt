@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.ui.BoardTaskDragCard
import com.johnsontech.kanbantasker.core.ui.BoardTaskDragSnapshot
import com.johnsontech.kanbantasker.core.ui.boardTaskDragSnapshotFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
@Suppress("LongParameterList")
internal fun WindowedWideBoard(
    columns: List<BoardColumnSummary>,
    state: BoardUiState,
    actions: BoardContentActions,
    navigation: BoardNavigationActions,
    columnActions: BoardColumnActions,
    onMoveSheet: (BoardTaskSummary) -> Unit,
    viewport: BoardRouteViewportState,
) {
    val row = rememberBoardHeaderListState(columns, viewport)
    val scope = rememberCoroutineScope()
    val gapPx = with(LocalDensity.current) { 10.dp.toPx() }
    val drag = remember(row, gapPx) { WideBoardDrag(scope, row, gapPx) }
    val generation = state.read.generation
    DisposableEffect(generation) {
        onDispose {
            drag.clear()
            actions.reads.focused(emptySet(), generation)
        }
    }
    BoardHeaderViewportEffect(row, columns, state, actions.reads, viewport::rememberHeader)
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds().onGloballyPositioned { drag.boardBounds = it.boundsInRoot() }) {
        // Interior scroll offsets can expose a partial column on each edge.
        val width = BoardLayoutPolicy.columnWidth(maxWidth)
        LazyRow(
            state = row,
            modifier = Modifier.fillMaxSize().testTag("board-columns"),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(columns, key = { it.column.id }) { column ->
                WideColumn(column, state, actions, navigation, columnActions, onMoveSheet, drag, width, viewport)
            }
        }
        drag.active?.let { active ->
            Box(
                Modifier
                    .offset {
                        val origin = active.pointer - active.grabOffset - drag.boardBounds.topLeft
                        IntOffset(origin.x.roundToInt(), origin.y.roundToInt())
                    }.width(with(LocalDensity.current) { active.widthPx.toDp() })
                    .testTag("board-drag-preview")
                    .graphicsLayer {
                        alpha = .92f
                        shadowElevation = 10.dp.toPx()
                    },
            ) { BoardTaskDragCard(active.appearance) }
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun WideColumn(
    column: BoardColumnSummary,
    state: BoardUiState,
    actions: BoardContentActions,
    navigation: BoardNavigationActions,
    columnActions: BoardColumnActions,
    onMoveSheet: (BoardTaskSummary) -> Unit,
    drag: WideBoardDrag,
    width: androidx.compose.ui.unit.Dp,
    viewport: BoardRouteViewportState,
) {
    val id = column.column.id
    val captureAppearance = boardTaskDragSnapshotFactory(state.tagCatalog)
    val entry = restoredBoardColumnEntry(state, viewport, id, actions.reads)
    val list = rememberBoardTaskWindowListState(entry, viewport, id)
    DisposableEffect(id, list) {
        drag.lists[id] = list
        onDispose { drag.forgetColumn(id) }
    }
    val raw = entry?.window ?: BoardTaskWindowState()
    val insertion = drag.targetInsertion(id, raw, state.pendingTaskIds)
    val shown = BoardPendingPresentation.window(column, raw, state.moveOverlays)
    val callbacks = windowCallbacks(id, entry?.token, actions.reads).rememberIn(viewport, id)
    Box(Modifier.onGloballyPositioned { drag.columns[id] = it.boundsInRoot() }) {
        WindowedBoardColumn(
            column = BoardPendingPresentation.header(column, state.moveOverlays),
            window = shown,
            listState = list,
            callbacks =
                callbacks.copy(bounds = { drag.viewports[id] = it }, cardBounds = { taskId, bounds ->
                    drag.rememberCardBounds(id, taskId, bounds)
                }),
            interactions =
                BoardTaskWindowInteractions(
                    navigation.openTask,
                    onMoveSheet,
                    dragStart = { task, _, point ->
                        drag.start(task, id, point, state.read.generation, captureAppearance(task))
                        actions.reads.focused(setOf(id), state.read.generation)
                    },
                    drag = { delta ->
                        drag.update(delta)
                        actions.reads.focused(listOfNotNull(drag.active?.source, drag.target()).toSet(), state.read.generation)
                    },
                    dragEnd = {
                        drag.drop(state)?.let(actions.moveTask)
                        drag.clear()
                        actions.reads.focused(emptySet(), state.read.generation)
                    },
                    dragCancel = {
                        drag.clear()
                        actions.reads.focused(emptySet(), state.read.generation)
                    },
                ),
            tagCatalog = state.tagCatalog,
            pending = state.pendingTaskIds,
            collapsed = id in state.collapsedColumns,
            reorderEnabled = BoardPresentationPolicy.canDirectReorder(state.search, state.sort, state.showArchived),
            onToggle = { actions.toggleColumn(id) },
            onCreateTask = { navigation.createTask(column.column.columnName) },
            onEdit = { columnActions.edit(column.column) },
            onDelete = { columnActions.delete(id) },
            onReorderTasks = { actions.showTaskReorder(id) },
            width = width,
            preview = drag.preview(id, shown, insertion, state.pendingTaskIds),
            onPlaceholderBounds = { bounds -> drag.rememberSlot(id, raw, state.pendingTaskIds, insertion, bounds) },
        )
    }
}

private data class WideDrag(
    val task: BoardTaskSummary,
    val source: Int,
    val pointer: Offset,
    val generation: Long,
    val heightPx: Int,
    val widthPx: Float,
    val grabOffset: Offset,
    val appearance: BoardTaskDragSnapshot,
)

/** One active gesture; geometry maps contain only composed columns. */
private class WideBoardDrag(
    private val scope: CoroutineScope,
    private val row: LazyListState,
    private val gapPx: Float,
) {
    var active by mutableStateOf<WideDrag?>(null)
    var boardBounds = Rect.Zero
    val columns = mutableMapOf<Int, Rect>()
    val viewports = mutableMapOf<Int, Rect>()
    val lists = mutableMapOf<Int, LazyListState>()
    val cardBounds = mutableMapOf<Int, MutableMap<Int, Rect>>()
    private var scrollJob: Job? = null
    private var verticalScrollJob: Job? = null
    private var slot: DragSlot? = null
    private val scrollEpochs = mutableStateMapOf<Int, Int>()

    fun forgetColumn(id: Int) {
        lists.remove(id)
        columns.remove(id)
        viewports.remove(id)
        cardBounds.remove(id)
        if (slot?.columnId == id) slot = null
    }

    fun rememberCardBounds(
        columnId: Int,
        taskId: Int,
        bounds: Rect?,
    ) {
        val cards = cardBounds.getOrPut(columnId) { mutableMapOf() }
        if (bounds == null) cards.remove(taskId) else cards[taskId] = bounds
    }

    fun start(
        task: BoardTaskSummary,
        source: Int,
        pointer: Offset,
        generation: Long,
        appearance: BoardTaskDragSnapshot,
    ) {
        val bounds = cardBounds[source]?.get(task.id) ?: return
        slot = null
        scrollEpochs.clear()
        active =
            WideDrag(
                task,
                source,
                pointer,
                generation,
                bounds.height.roundToInt().coerceAtLeast(1),
                bounds.width,
                pointer - bounds.topLeft,
                appearance,
            )
    }

    fun clear() {
        active = null
        slot = null
        scrollJob?.cancel()
        verticalScrollJob?.cancel()
    }

    fun target(): Int? = active?.let { current -> columns.entries.firstOrNull { it.value.contains(current.pointer) }?.key }

    fun targetInsertion(
        id: Int,
        window: BoardTaskWindowState,
        pending: Set<Int>,
    ): Int? =
        if (target() == id) {
            // Input, scroll epochs and window membership drive targeting. A layout produced
            // by the preview must not recursively retarget and remeasure that same preview.
            Snapshot.withoutReadObservation { insertion(id, window, pending) }
        } else {
            null
        }

    fun update(delta: Offset) {
        val current = active ?: return
        val oldTarget = target()
        val next = current.copy(pointer = current.pointer + delta)
        active = next
        if (oldTarget != target()) slot = null
        verticalScrollJob?.cancel()
        verticalScrollJob = scope.launch { scrollVerticalAtPointer() }
        if (scrollJob?.isActive == true) return
        scrollJob =
            scope.launch {
                while (isActive && active != null) {
                    val pointer = active?.pointer ?: break
                    row.scrollBy(boardEdgeScrollDelta(pointer.x, boardBounds.left, boardBounds.right, gapPx / 10f))
                    delay(16)
                }
            }
    }

    private suspend fun scrollVerticalAtPointer() {
        val pointer = active?.pointer ?: return
        val target = target() ?: return
        val viewport = viewports[target] ?: return
        val consumed = lists[target]?.scrollBy(boardVerticalDragDelta(pointer.y, viewport.top, viewport.bottom)) ?: 0f
        if (consumed != 0f) scrollEpochs[target] = (scrollEpochs[target] ?: 0) + 1
    }

    fun insertion(
        id: Int,
        window: BoardTaskWindowState,
        pending: Set<Int>,
    ): Int? {
        val current = active ?: return null
        val viewport = viewports[id] ?: return null
        val list = lists[id] ?: return null
        val rows = window.items.filterNot { it.id == current.task.id || it.id in pending }
        val visible = visibleDragCards(rows, list.layoutInfo.visibleItemsInfo, cardBounds[id].orEmpty(), viewport)
        val retained =
            slot?.takeIf {
                it.columnId == id &&
                    it.taskIds == rows.map { task -> task.id } &&
                    viewport.contains(current.pointer) &&
                    it.bounds.contains(current.pointer)
            }
        return retained?.index ?: BoardDropGeometry.insertionIndex(visible, current.pointer.y - viewport.top, rows.size)
    }

    fun rememberSlot(
        id: Int,
        window: BoardTaskWindowState,
        pending: Set<Int>,
        index: Int?,
        bounds: Rect?,
    ) {
        val current = active ?: return
        if (bounds == null) {
            if (slot?.columnId == id) slot = null
        } else if (index != null) {
            val ids = window.items.filterNot { it.id == current.task.id || it.id in pending }.map { it.id }
            slot = DragSlot(id, index, ids, bounds)
        }
    }

    fun preview(
        id: Int,
        window: BoardTaskWindowState,
        insertion: Int?,
        pending: Set<Int>,
    ): BoardDragPreview? {
        val current = active ?: return null
        val source = if (id == current.source) window.items.indexOfFirst { it.id == current.task.id } else -1
        val eligible = window.items.filterNot { it.id == current.task.id || it.id in pending }
        val nextId = insertion?.let { eligible.getOrNull(it)?.id }
        val rawIndex = insertion?.let { if (nextId == null) window.items.size else window.items.indexOfFirst { it.id == nextId } }
        return BoardDragPreview(current.task.id, current.heightPx, source, rawIndex, scrollEpochs[id] ?: 0)
    }

    fun drop(state: BoardUiState): BoardDropIntent? {
        val current = active ?: return null
        if (current.generation != state.read.generation) return null
        val target = target() ?: return null
        return dropInColumn(current, target, state)
    }

    private fun dropInColumn(
        current: WideDrag,
        target: Int,
        state: BoardUiState,
    ): BoardDropIntent? {
        val window =
            state.read.tasks.columns[target]
                ?.window ?: return null
        val index = insertion(target, window, state.pendingTaskIds) ?: return null
        val rows = window.items.filterNot { it.id == current.task.id || it.id in state.pendingTaskIds }
        return BoardDropIntent(current.task.id, target, rows.getOrNull(index)?.id, rows.getOrNull(index - 1)?.id, current.generation)
    }
}

private data class DragSlot(
    val columnId: Int,
    val index: Int,
    val taskIds: List<Int>,
    val bounds: Rect,
)
