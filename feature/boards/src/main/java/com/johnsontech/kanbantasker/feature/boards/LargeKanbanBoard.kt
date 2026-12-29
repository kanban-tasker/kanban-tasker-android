@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
@Suppress("LongParameterList")
internal fun LargeBoard(
    columns: List<KanbanColumn>,
    displayTasks: List<KanbanTask>,
    interactionTasks: List<KanbanTask>,
    authoritativeTaskCounts: Map<String, Int>,
    tagCatalog: List<TaskTag>,
    collapsed: Set<Int>,
    pending: Set<Int>,
    reorderEnabled: Boolean,
    onToggle: (Int) -> Unit,
    onMove: (Int, String, List<KanbanTask>, Int) -> Unit,
    onOpenTask: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
    onCreateTask: (String) -> Unit,
    onEditColumn: (KanbanColumn) -> Unit,
    onDeleteColumn: (KanbanColumn) -> Unit,
    onReorderTasks: (Int) -> Unit,
) {
    val rowState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val measurements =
        BoardDragMeasurements(
            columnStridePx = with(density) { 336.dp.toPx() },
            horizontalAutoScrollThresholdPx = with(density) { 260.dp.toPx() },
            verticalAutoScrollThresholdPx = with(density) { 180.dp.toPx() },
        )
    val columnListStates = rememberColumnListStates(columns)
    val autoScrollContext =
        BoardAutoScrollContext(columns, rowState, columnListStates, measurements, scope)
    var drag by remember { mutableStateOf<BoardDrag?>(null) }
    val targetColumnIndex = targetColumnIndex(columns, drag, measurements.columnStridePx)
    val targetTasks = tasksForTarget(columns, interactionTasks, targetColumnIndex)
    val insertionIndex = insertionIndex(columns, columnListStates, drag, targetColumnIndex, targetTasks.size)

    Box(Modifier.fillMaxSize()) {
        LargeBoardColumns(
            columns = columns,
            tasks = displayTasks,
            authoritativeTaskCounts = authoritativeTaskCounts,
            tagCatalog = tagCatalog,
            collapsed = collapsed,
            pending = pending,
            rowState = rowState,
            columnListStates = columnListStates,
            targetColumnIndex = targetColumnIndex,
            insertionIndex = insertionIndex,
            reorderEnabled = reorderEnabled,
            currentDrag = { drag },
            autoScrollContext = autoScrollContext,
            onToggle = onToggle,
            onMoveSheet = onMoveSheet,
            onOpenTask = onOpenTask,
            onCreateTask = onCreateTask,
            onEditColumn = onEditColumn,
            onDeleteColumn = onDeleteColumn,
            onReorderTasks = onReorderTasks,
            onDragChange = { drag = it },
            onDragEnd = {
                val currentTarget = targetColumnIndex(columns, drag, measurements.columnStridePx)
                val currentTargetTasks = tasksForTarget(columns, interactionTasks, currentTarget)
                val currentInsertion =
                    insertionIndex(columns, columnListStates, drag, currentTarget, currentTargetTasks.size)
                val dropTarget = resolveDropTarget(currentTarget, columns, currentTargetTasks, currentInsertion)
                finishDrag(drag, dropTarget, onMove)
                drag = null
            },
        )
        BoardDragOverlay(drag)
    }
}

@Composable
internal fun rememberColumnListStates(columns: List<KanbanColumn>): Map<Int, LazyListState> {
    val retained = remember(columns.firstOrNull()?.boardId) { mutableMapOf<Int, LazyListState>() }
    val current =
        remember(columns.map(KanbanColumn::id), retained) {
            columns.associate { column -> column.id to (retained[column.id] ?: LazyListState()) }
        }
    SideEffect {
        retained.clear()
        retained.putAll(current)
    }
    return current
}

@Composable
@Suppress("LongParameterList")
private fun LargeBoardColumns(
    columns: List<KanbanColumn>,
    tasks: List<KanbanTask>,
    authoritativeTaskCounts: Map<String, Int>,
    tagCatalog: List<TaskTag>,
    collapsed: Set<Int>,
    pending: Set<Int>,
    rowState: LazyListState,
    columnListStates: Map<Int, LazyListState>,
    targetColumnIndex: Int?,
    insertionIndex: Int?,
    reorderEnabled: Boolean,
    currentDrag: () -> BoardDrag?,
    autoScrollContext: BoardAutoScrollContext,
    onToggle: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
    onOpenTask: (Int) -> Unit,
    onCreateTask: (String) -> Unit,
    onEditColumn: (KanbanColumn) -> Unit,
    onDeleteColumn: (KanbanColumn) -> Unit,
    onReorderTasks: (Int) -> Unit,
    onDragChange: (BoardDrag?) -> Unit,
    onDragEnd: () -> Unit,
) {
    LazyRow(
        state = rowState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(columns, key = KanbanColumn::id) { column ->
            LargeBoardColumnItem(
                column = column,
                columnIndex = columns.indexOf(column),
                tasks = tasks.filter { it.category == column.columnName },
                authoritativeTaskCount = authoritativeTaskCounts[column.columnName] ?: 0,
                tagCatalog = tagCatalog,
                collapsed = column.id in collapsed,
                pending = pending,
                insertionIndex = insertionIndex.takeIf { targetColumnIndex == columns.indexOf(column) },
                reorderEnabled = reorderEnabled,
                listState = requireNotNull(columnListStates[column.id]),
                currentDrag = currentDrag,
                autoScrollContext = autoScrollContext,
                onToggle = onToggle,
                onMoveSheet = onMoveSheet,
                onOpenTask = onOpenTask,
                onCreateTask = onCreateTask,
                onEditColumn = onEditColumn,
                onDeleteColumn = onDeleteColumn,
                onReorderTasks = onReorderTasks,
                onDragChange = onDragChange,
                onDragEnd = onDragEnd,
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun LargeBoardColumnItem(
    column: KanbanColumn,
    columnIndex: Int,
    tasks: List<KanbanTask>,
    authoritativeTaskCount: Int,
    tagCatalog: List<TaskTag>,
    collapsed: Boolean,
    pending: Set<Int>,
    insertionIndex: Int?,
    reorderEnabled: Boolean,
    listState: LazyListState,
    currentDrag: () -> BoardDrag?,
    autoScrollContext: BoardAutoScrollContext,
    onToggle: (Int) -> Unit,
    onMoveSheet: (KanbanTask) -> Unit,
    onOpenTask: (Int) -> Unit,
    onCreateTask: (String) -> Unit,
    onEditColumn: (KanbanColumn) -> Unit,
    onDeleteColumn: (KanbanColumn) -> Unit,
    onReorderTasks: (Int) -> Unit,
    onDragChange: (BoardDrag?) -> Unit,
    onDragEnd: () -> Unit,
) {
    BoardColumn(
        column = column,
        tasks = tasks,
        authoritativeTaskCount = authoritativeTaskCount,
        tagCatalog = tagCatalog,
        listState = listState,
        collapsed = collapsed,
        pending = pending,
        insertionIndex = insertionIndex,
        reorderEnabled = reorderEnabled,
        onToggle = { onToggle(column.id) },
        onOpenTask = onOpenTask,
        onMoveSheet = onMoveSheet,
        onCreateTask = { onCreateTask(column.columnName) },
        onEdit = { onEditColumn(column) },
        onDelete = { onDeleteColumn(column) },
        onReorderTasks = { onReorderTasks(column.id) },
        onDragStart = { task, index, pointerPosition ->
            onDragChange(startDrag(task, index, columnIndex, pointerPosition, listState))
        },
        onDrag = { delta ->
            val activeDrag = currentDrag()
            val updated = activeDrag?.copy(offset = activeDrag.offset + delta)
            onDragChange(updated)
            updated?.let {
                autoScrollBoard(it, autoScrollContext)
            }
        },
        onDragEnd = onDragEnd,
    )
}

private fun startDrag(
    task: KanbanTask,
    taskIndex: Int,
    columnIndex: Int,
    pointerPosition: Offset,
    listState: LazyListState,
): BoardDrag {
    val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == taskIndex }
    return BoardDrag(
        task = task,
        originColumnIndex = columnIndex,
        originViewportY = (item?.offset ?: 0) + pointerPosition.y,
    )
}

private fun autoScrollBoard(
    drag: BoardDrag,
    context: BoardAutoScrollContext,
) {
    if (abs(drag.offset.x) > context.measurements.horizontalAutoScrollThresholdPx) {
        context.scope.launch { context.rowState.scrollBy(if (drag.offset.x > 0) 18f else -18f) }
    }
    if (abs(drag.offset.y) > context.measurements.verticalAutoScrollThresholdPx) {
        val destination = targetColumnIndex(context.columns, drag, context.measurements.columnStridePx) ?: return
        context.scope.launch {
            context.columnListStates[context.columns[destination].id]?.scrollBy(if (drag.offset.y > 0) 18f else -18f)
        }
    }
}

private fun targetColumnIndex(
    columns: List<KanbanColumn>,
    drag: BoardDrag?,
    columnStridePx: Float,
): Int? {
    drag ?: return null
    if (columns.isEmpty()) return null
    return (drag.originColumnIndex + drag.offset.x / columnStridePx).roundToInt().coerceIn(columns.indices)
}

private fun tasksForTarget(
    columns: List<KanbanColumn>,
    tasks: List<KanbanTask>,
    targetColumnIndex: Int?,
): List<KanbanTask> {
    val target = targetColumnIndex ?: return emptyList()
    return tasks.filter { it.category == columns[target].columnName }
}

private fun insertionIndex(
    columns: List<KanbanColumn>,
    listStates: Map<Int, LazyListState>,
    drag: BoardDrag?,
    targetColumnIndex: Int?,
    taskCount: Int,
): Int? {
    val activeDrag = drag ?: return null
    val destination = targetColumnIndex ?: return null
    val listState = listStates[columns[destination].id] ?: return null
    val visibleItems =
        listState.layoutInfo.visibleItemsInfo.map { item ->
            VisibleBoardItem(item.index, item.offset, item.size)
        }
    return BoardDropGeometry.insertionIndex(
        visibleItems,
        activeDrag.originViewportY + activeDrag.offset.y,
        taskCount,
    )
}

private fun resolveDropTarget(
    targetColumnIndex: Int?,
    columns: List<KanbanColumn>,
    targetTasks: List<KanbanTask>,
    insertionIndex: Int?,
): BoardDropTarget? {
    val target = targetColumnIndex ?: return null
    return BoardDropTarget(
        category = columns[target].columnName,
        tasks = targetTasks,
        insertionIndex = insertionIndex ?: targetTasks.size,
    )
}

private fun finishDrag(
    drag: BoardDrag?,
    target: BoardDropTarget?,
    onMove: (Int, String, List<KanbanTask>, Int) -> Unit,
) {
    val activeDrag = drag ?: return
    target ?: return
    onMove(
        activeDrag.task.id,
        target.category,
        target.tasks,
        target.insertionIndex,
    )
}

@Composable
private fun BoardDragOverlay(drag: BoardDrag?) {
    drag ?: return
    Surface(
        tonalElevation = 10.dp,
        shadowElevation = 10.dp,
        modifier =
            Modifier.width(288.dp).padding(24.dp).graphicsLayer {
                translationX = drag.offset.x
                translationY = drag.offset.y
                alpha = .92f
            },
    ) {
        Text(drag.task.title, Modifier.padding(16.dp), style = MaterialTheme.typography.titleSmall)
    }
}

private data class BoardDragMeasurements(
    val columnStridePx: Float,
    val horizontalAutoScrollThresholdPx: Float,
    val verticalAutoScrollThresholdPx: Float,
)

private data class BoardAutoScrollContext(
    val columns: List<KanbanColumn>,
    val rowState: LazyListState,
    val columnListStates: Map<Int, LazyListState>,
    val measurements: BoardDragMeasurements,
    val scope: CoroutineScope,
)

private data class BoardDropTarget(
    val category: String,
    val tasks: List<KanbanTask>,
    val insertionIndex: Int,
)

private data class BoardDrag(
    val task: KanbanTask,
    val originColumnIndex: Int,
    val originViewportY: Float,
    val offset: Offset = Offset.Zero,
)
