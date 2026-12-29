package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A bounded, task-summary-only draft. Unsaved rows remain pinned, never evicted beneath an edit. */
internal class TaskOrderWindow(
    reader: BoardTaskPageRepository,
    scope: CoroutineScope,
) {
    private val window = BoardTaskWindowController(reader, scope)
    private val mutableState = MutableStateFlow(TaskReorderUiState())
    val state = mutableState.asStateFlow()
    private var restoring = false
    private var restoreReads = 0
    private var requiredReadVersion = 0L

    init {
        scope.launch { window.state.collect(::publish) }
    }

    fun open(
        owner: CollectionOwner,
        workspaceId: Int,
        boardId: Int,
        column: KanbanColumn,
        restored: TaskReorderUiState = TaskReorderUiState(),
    ) {
        close()
        restoring = restored.dirty
        restoreReads = 0
        mutableState.value = restored.copy(columnId = column.id, columnName = column.columnName, window = BoardTaskWindowState())
        window.open(owner, workspaceId, BoardTaskPageQuery(boardId, column.id, anchorTaskId = restored.authoritativeTaskIds.firstOrNull()))
    }

    fun close() {
        mutableState.value = TaskReorderUiState()
        restoring = false
        window.close()
    }

    fun move(
        taskId: Int,
        delta: Int,
    ) {
        mutableState.value = state.value.move(taskId, delta)
        window.pin(if (state.value.dirty) state.value.authoritativeTaskIds.toSet() else emptySet())
    }

    fun confirmDiscard(visible: Boolean) {
        mutableState.value = state.value.copy(discardConfirmationVisible = visible)
    }

    fun beginSave(): TaskReorderUiState? {
        val current = state.value.takeIf { it.canSave } ?: return null
        mutableState.value = current.copy(saving = true, error = null, discardConfirmationVisible = false)
        return current
    }

    fun fail(error: AppError) {
        requiredReadVersion = window.state.value.readVersion
        val deadline =
            if (error is AppError.RateLimited) {
                System.nanoTime() / 1_000_000L +
                    error.retryAfterMillis.coerceAtLeast(
                        1_000L,
                    )
            } else {
                0L
            }
        mutableState.value =
            state.value.copy(
                saving = false,
                readRequired = true,
                error = error,
                window = state.value.window.copy(retryNotBeforeMillis = deadline),
            )
    }

    fun refresh() {
        if (!state.value.saving && System.nanoTime() / 1_000_000L >= state.value.window.retryNotBeforeMillis) window.refresh()
    }

    fun read(preceding: Boolean) {
        if (!state.value.dirty && !state.value.saving) window.read(preceding)
    }

    fun viewport(value: BoardTaskViewport) = window.rememberViewport(value.taskId, value.offset)

    private fun publish(next: BoardTaskWindowState) {
        val current = state.value
        if (!current.visible) return
        // A queued pin/viewport publication is not a read receipt and cannot clear a failed write.
        if (current.readRequired && !restoring && next.readVersion <= requiredReadVersion) {
            mutableState.value =
                current.copy(
                    window = next.copy(retryNotBeforeMillis = maxOf(next.retryNotBeforeMillis, current.window.retryNotBeforeMillis)),
                    error = next.error ?: current.error,
                )
            return
        }
        if (restoring) {
            publishRestoration(current, next)
        } else {
            mutableState.value = current.rebase(next)
        }
    }

    private fun publishRestoration(
        current: TaskReorderUiState,
        next: BoardTaskWindowState,
    ) {
        if (next.loaded && !next.loading && next.error == null) {
            restore(next)
        } else {
            mutableState.value = current.copy(window = next, error = next.error ?: current.error)
        }
    }

    private fun restore(next: BoardTaskWindowState) {
        val current = state.value
        val retained = next.items.map { it.id }.toSet()
        if (current.authoritativeTaskIds.all(retained::contains)) {
            restoring = false
            mutableState.value = current.rebase(next)
            window.pin(state.value.authoritativeTaskIds.toSet())
        } else if (next.hasMore && ++restoreReads < MAX_RESTORE_READS && next.items.size < BoardTaskWindowRetention.LIMIT) {
            mutableState.value = current.copy(window = next.copy(loaded = false))
            window.read(false)
        } else {
            mutableState.value =
                current.copy(
                    window = next,
                    readRequired = true,
                    error = AppError.Conflict("This saved task order changed. Discard it to read a fresh order."),
                )
        }
    }

    private companion object {
        const val MAX_RESTORE_READS = 6
    }
}
