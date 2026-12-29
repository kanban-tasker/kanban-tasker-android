package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Bounded, owner-scoped recent windows avoid reloading every time a column leaves composition. */
internal class BoardTaskWindows(
    private val reader: BoardTaskPageRepository,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutableState = MutableStateFlow(BoardTaskWindowsState())
    val state = mutableState.asStateFlow()
    private var selection: BoardTaskWindowSelection? = null
    private val slots = linkedMapOf<Int, Slot>()
    private val bookmarks = linkedMapOf<Int, BoardTaskViewport>()
    private var slotSequence = 0L
    private var projectingReceipt = false
    private val ownerObservation =
        scope.launch {
            reader.collectionOwner.collect { owner -> if (selection?.owner != owner) close() }
        }

    fun activate(
        next: BoardTaskWindowSelection,
        columnIds: Set<Int>,
    ) {
        // Refuse an invalid visibility update atomically, before closing any existing column.
        require(columnIds.size <= MAX_COLUMNS && columnIds.all { it > 0 })
        if (selection != next) {
            close()
            selection = next
        }
        val token = state.value.generation
        slots.retainRecent(columnIds)
        (columnIds - slots.keys).forEach { id ->
            if (selection != next || token != state.value.generation) return@forEach
            openSlot(id, next)
        }
        publish()
    }

    private fun openSlot(
        id: Int,
        selected: BoardTaskWindowSelection,
    ) {
        val token = state.value.generation
        val window = BoardTaskWindowController(reader, scope, nowMillis)
        val observation =
            scope.launch {
                window.state.collect { if (token == state.value.generation && slots[id]?.window === window) publish() }
            }
        slots[id] = Slot(++slotSequence, window, observation, bookmarks[id])
        window.open(selected.owner, selected.workspaceId, selected.query(id, bookmarks[id]?.taskId))
    }

    fun restoreViewport(
        columnId: Int,
        token: Long,
        viewport: BoardTaskViewport,
    ) {
        val current = slots.owned(columnId, token) ?: return
        val selected = selection ?: return
        if (viewport.taskId <= 0 ||
            current.state.value.items
                .any { it.id == viewport.taskId }
        ) {
            return
        }
        // Replace only this actor. Other layouts keep their UI bookmarks, while
        // callbacks and late responses from the evicted window lose their token.
        bookmarks.saveBookmark(columnId, viewport)
        slots.remove(columnId)?.dispose()
        openSlot(columnId, selected)
        publish()
    }

    fun close() {
        slots.values.forEach(Slot::dispose)
        slots.clear()
        bookmarks.clear()
        selection = null
        mutableState.value = BoardTaskWindowsState(generation = state.value.generation + 1)
    }

    fun dispose() {
        close()
        ownerObservation.cancel()
    }

    fun rememberViewport(
        columnId: Int,
        token: Long,
        viewport: BoardTaskViewport,
    ) {
        val window = slots.owned(columnId, token) ?: return
        if (window.state.value.items
                .none { it.id == viewport.taskId }
        ) {
            return
        }
        window.rememberViewport(viewport.taskId, viewport.offset)
        bookmarks.saveBookmark(columnId, viewport)
    }

    fun pin(
        columnId: Int,
        token: Long,
        taskIds: Set<Int>,
    ) = slots.owned(columnId, token)?.pin(taskIds)

    fun more(
        columnId: Int,
        token: Long,
    ) = slots.owned(columnId, token)?.more()

    fun previous(
        columnId: Int,
        token: Long,
    ) = slots.owned(columnId, token)?.previous()

    fun refresh(
        columnId: Int,
        token: Long,
    ) = slots.owned(columnId, token)?.refresh()

    fun acknowledgeMove(
        captured: BoardTaskWindowSelection,
        sourceColumnId: Int,
        intent: BoardTaskMove,
        receipt: MoveTaskResult,
    ): Boolean {
        if (selection != captured || intent.boardId != captured.boardId) return false
        val plan =
            BoardTaskMoveProjection.create(sourceColumnId, intent, receipt, slots.mapValues { it.value.window.moveContext })
                ?: return false
        // Immediate collectors must not publish an intermediate source-only/target-only state.
        projectingReceipt = true
        try {
            plan.forEach { (id, planned) -> slots.getValue(id).window.applyMove(planned) }
        } finally {
            projectingReceipt = false
        }
        publish()
        return true
    }

    private fun publish() {
        if (projectingReceipt) return
        val denied =
            slots.values.firstNotNullOfOrNull { slot ->
                slot.window.state.value.error
                    ?.takeIf(::deniesContent)
            }
        if (denied != null) {
            close()
            mutableState.value = state.value.copy(error = denied)
            return
        }
        mutableState.value =
            state.value.copy(
                columns = slots.mapValues { BoardTaskWindowEntry(it.value.token, it.value.window.state.value, it.value.initialViewport) },
            )
    }

    private fun deniesContent(error: AppError): Boolean =
        error is AppError.Authentication || error is AppError.Access || error is AppError.FeatureDenied

    companion object {
        const val MAX_COLUMNS = 8
        const val MAX_BOOKMARKS = 32
    }
}

private fun MutableMap<Int, Slot>.retainRecent(visible: Set<Int>) {
    // Touch existing visible windows, then evict the least recent hidden window
    // before allocating. The eight-window memory bound is unchanged.
    visible.forEach { id -> remove(id)?.let { this[id] = it } }
    val missing = (visible - keys).size
    while (size + missing > BoardTaskWindows.MAX_COLUMNS) {
        val oldest = keys.first { it !in visible }
        remove(oldest)?.dispose()
    }
}

private fun MutableMap<Int, BoardTaskViewport>.saveBookmark(
    columnId: Int,
    viewport: BoardTaskViewport,
) {
    remove(columnId)
    this[columnId] = viewport.copy(offset = viewport.offset.coerceAtLeast(0))
    while (size > BoardTaskWindows.MAX_BOOKMARKS) remove(keys.first())
}

private fun Map<Int, Slot>.owned(
    columnId: Int,
    token: Long,
): BoardTaskWindowController? = this[columnId]?.takeIf { it.token == token }?.window

private data class Slot(
    val token: Long,
    val window: BoardTaskWindowController,
    val observation: Job,
    val initialViewport: BoardTaskViewport?,
) {
    fun dispose() {
        observation.cancel()
        window.dispose()
    }
}
