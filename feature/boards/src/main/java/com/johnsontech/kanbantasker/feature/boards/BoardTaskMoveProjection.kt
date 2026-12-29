package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.TaskOrder

/** Plans every visible actor before publishing any; refusal never half-moves a card. */
internal object BoardTaskMoveProjection {
    fun create(
        sourceColumnId: Int,
        intent: BoardTaskMove,
        receipt: MoveTaskResult,
        windows: Map<Int, BoardTaskWindowMoveContext>,
    ): Map<Int, BoardTaskWindowState>? {
        if (receipt.requiresColumnRefresh) return null
        val input = prepare(sourceColumnId, intent, receipt, windows) ?: return null
        val result = mutableMapOf<Int, BoardTaskWindowState>()
        for ((id, context) in windows) {
            val planned = plan(id, input, context) ?: return null
            result[id] = planned
        }
        return result
    }

    private fun prepare(
        sourceColumnId: Int,
        intent: BoardTaskMove,
        receipt: MoveTaskResult,
        windows: Map<Int, BoardTaskWindowMoveContext>,
    ): BoardTaskMoveProjectionInput? {
        if (!validReceipt(intent, receipt) || windows.values.any { !supports(it, intent) }) return null
        val target = windows[intent.effectiveColumnId] ?: return null
        val original = windows[sourceColumnId]?.state?.items?.singleOrNull { it.id == intent.taskId } ?: return null
        return if (validPlacement(sourceColumnId, intent, target, windows)) {
            BoardTaskMoveProjectionInput(sourceColumnId, intent, receipt, original)
        } else {
            null
        }
    }

    private fun supports(
        context: BoardTaskWindowMoveContext,
        intent: BoardTaskMove,
    ): Boolean {
        val query = context.query ?: return false
        return query.boardId == intent.boardId &&
            query.sort == "manual" &&
            query.archive == "active" &&
            query.query.isBlank() &&
            context.state.loaded &&
            context.state.collectionVersion == intent.collectionVersion
    }

    private fun validReceipt(
        intent: BoardTaskMove,
        receipt: MoveTaskResult,
    ): Boolean {
        val expected = revision(intent.collectionVersion) ?: return false
        val revision = revision(receipt.collectionVersion) ?: return false
        if (revision <= expected || receipt.clientMoveId != intent.clientMoveId) return false
        return matchesTask(intent, receipt.task) && validOrders(receipt)
    }

    private fun matchesTask(
        intent: BoardTaskMove,
        task: KanbanTask,
    ): Boolean =
        task.id == intent.taskId &&
            task.boardId == intent.boardId &&
            task.category == intent.category &&
            !task.isArchived &&
            !intent.isArchived

    private fun validOrders(receipt: MoveTaskResult): Boolean {
        val orders = receipt.affectedTasks
        if (orders.any { it.id <= 0 } || orders.map { it.id }.distinct().size != orders.size) return false
        val moved = orders.singleOrNull { it.id == receipt.task.id } ?: return false
        return moved.category == receipt.task.category && moved.positionKey == receipt.task.positionKey
    }

    private fun validPlacement(
        sourceColumnId: Int,
        intent: BoardTaskMove,
        target: BoardTaskWindowMoveContext,
        windows: Map<Int, BoardTaskWindowMoveContext>,
    ): Boolean {
        val owners = windows.filterValues { window -> window.state.items.any { it.id == intent.taskId } }.keys
        if (owners != setOf(sourceColumnId)) return false
        val neighbors = listOfNotNull(intent.afterTaskId, intent.beforeTaskId)
        if (neighbors.any { neighbor -> target.state.items.none { it.id == neighbor } }) return false
        // Earlier queued moves may have filled a target that was empty when this
        // intent was captured. A complete target can adopt the guarded receipt's
        // real position without inventing neighbors or reloading every actor.
        val completeTarget = !target.state.hasEarlier && !target.state.hasMore && target.state.items.size == target.state.totalCount
        return neighbors.isNotEmpty() || completeTarget
    }

    private fun plan(
        columnId: Int,
        input: BoardTaskMoveProjectionInput,
        context: BoardTaskWindowMoveContext,
    ): BoardTaskWindowState? {
        val changed = updateRows(context.state.items, input.intent.taskId, input.affected) ?: return null
        val combined =
            (if (columnId == input.intent.effectiveColumnId) changed + input.moved else changed).sortedWith(
                compareBy<BoardTaskSummary> { it.positionKey }.thenBy { it.id },
            )
        val rows = BoardTaskWindowRetention.retain(combined, context.viewport, context.pins, false) ?: return null
        if (columnId == input.intent.effectiveColumnId && rows.none { it.id == input.intent.taskId }) return null
        return stateFor(columnId, input, context.state)?.copy(
            items = rows,
            hasEarlier = context.state.hasEarlier || rows.firstOrNull()?.id != combined.firstOrNull()?.id,
            hasMore = context.state.hasMore || rows.lastOrNull()?.id != combined.lastOrNull()?.id,
            restore = context.state.restore?.takeIf { mark -> rows.any { it.id == mark.taskId } },
        )
    }

    private fun stateFor(
        columnId: Int,
        input: BoardTaskMoveProjectionInput,
        current: BoardTaskWindowState,
    ): BoardTaskWindowState? {
        val delta = (if (columnId == input.intent.effectiveColumnId) 1 else 0) - (if (columnId == input.sourceColumnId) 1 else 0)
        val count = current.totalCount?.toLong()?.plus(delta) ?: return null
        if (count !in 0..Int.MAX_VALUE.toLong()) return null
        return current.copy(
            totalCount = count.toInt(),
            collectionVersion = input.receipt.collectionVersion,
            loading = false,
            error = current.error?.takeIf { it is AppError.RateLimited },
            interactionVersion = current.interactionVersion + 1,
        )
    }

    private fun updateRows(
        rows: List<BoardTaskSummary>,
        movedId: Int,
        affected: Map<Int, TaskOrder>,
    ): List<BoardTaskSummary>? {
        val retained = rows.filter { it.id != movedId }
        if (retained.any { row -> affected[row.id]?.category?.let { it != row.category } == true }) return null
        return retained.map { row -> affected[row.id]?.let { row.copy(positionKey = it.positionKey) } ?: row }
    }

    private fun revision(value: String?): Long? = value?.takeIf { it.all { character -> character in '0'..'9' } }?.toLongOrNull()
}
