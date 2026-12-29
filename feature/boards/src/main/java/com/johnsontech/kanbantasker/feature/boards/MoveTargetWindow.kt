package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Independent unfiltered100-header catalog plus two <=300-summary actors. No catalog enumeration. */
internal class MoveTargetWindow(
    columns: BoardColumnPageRepository,
    tasks: BoardTaskPageRepository,
    scope: CoroutineScope,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val headers = BoardHeaderWindow(columns, scope, nowMillis)
    private val source = BoardTaskWindowController(tasks, scope, nowMillis)
    private val target = BoardTaskWindowController(tasks, scope, nowMillis)
    private val mutableState = MutableStateFlow(MoveTargetUiState())
    val state = mutableState.asStateFlow()
    private var selection: BoardTaskWindowSelection? = null
    private var commandFailure: AppError? = null

    init {
        scope.launch { headers.state.collect { publish() } }
        scope.launch { source.state.collect { publish() } }
        scope.launch { target.state.collect { publish() } }
        scope.launch { tasks.collectionOwner.collect { next -> if (selection != null && next != selection?.owner) close() } }
    }

    fun open(
        captured: BoardTaskWindowSelection,
        task: BoardTaskSummary,
        column: KanbanColumn,
    ) {
        close()
        val unfiltered = captured.copy(filters = BoardColumnPageQuery(archive = "all"))
        selection = unfiltered
        mutableState.value = state.value.copy(task = task, sourceColumn = column, targetColumnId = column.id)
        headers.open(
            BoardHeaderSelection(
                unfiltered.owner,
                unfiltered.workspaceId,
                unfiltered.boardId,
                unfiltered.filters.copy(anchorColumnId = column.id),
            ),
        )
        source.open(unfiltered.owner, unfiltered.workspaceId, unfiltered.query(column.id, task.id))
        target.open(unfiltered.owner, unfiltered.workspaceId, unfiltered.query(column.id, null).copy(archive = "active"))
    }

    fun close() {
        selection = null
        commandFailure = null
        headers.close()
        source.close()
        target.close()
        mutableState.value = MoveTargetUiState(generation = state.value.generation + 1, targetToken = state.value.targetToken + 1)
    }

    fun select(
        columnId: Int,
        generation: Long,
    ) {
        val captured = selection ?: return
        val current = state.value
        if (generation != current.generation || !canRead() || current.targetColumnId == columnId) return
        if (current.headers.loading || current.source.loading || current.target.loading) return
        if (current.headers.items.none { it.column.id == columnId }) return
        mutableState.value =
            current.copy(targetColumnId = columnId, targetToken = current.targetToken + 1, error = null, target = BoardTaskWindowState())
        target.open(captured.owner, captured.workspaceId, captured.query(columnId, null).copy(archive = "active"))
    }

    fun readHeaders(
        preceding: Boolean,
        generation: Long,
    ) {
        if (generation != state.value.generation || !canRead()) return
        val rows = state.value.headers.items
        (if (preceding) rows.firstOrNull() else rows.lastOrNull())?.let { headers.rememberViewport(it.column.id, 0) }
        headers.read(preceding)
    }

    fun readTasks(
        preceding: Boolean,
        token: Long,
    ) {
        if (token == state.value.targetToken && canRead()) target.read(preceding)
    }

    fun viewport(
        value: BoardTaskViewport,
        token: Long,
    ) {
        if (token == state.value.targetToken) target.rememberViewport(value.taskId, value.offset)
    }

    fun refresh(generation: Long) {
        if (generation != state.value.generation || !canRead()) return
        commandFailure = null
        mutableState.value = state.value.copy(error = null)
        headers.refresh()
        source.refresh()
        target.refresh()
    }

    fun proof(intent: MoveTargetIntent): MoveTargetProof? {
        val current = state.value
        val captured = selection ?: return null
        if (!current.ready || intent.generation != current.generation || intent.targetToken != current.targetToken) return null
        if (intent.taskId != current.task?.id || intent.columnId != current.targetColumnId) return null
        val task = current.source.items.single { it.id == intent.taskId }
        val column =
            current.headers.items
                .single { it.column.id == intent.columnId }
                .column
        return MoveTargetProof(
            captured,
            requireNotNull(current.coherentVersion),
            BoardMovePlacement(requireNotNull(current.sourceColumn).id, task, column, current.target),
        )
    }

    fun saving(value: Boolean) {
        mutableState.value = state.value.copy(saving = value)
    }

    fun fail(error: AppError) {
        commandFailure = error
        mutableState.value = state.value.copy(saving = false, error = error)
    }

    private fun canRead(): Boolean {
        val current = state.value
        val deadline = maxOf(current.headers.retryNotBeforeMillis, current.source.retryNotBeforeMillis, current.target.retryNotBeforeMillis)
        return current.active && !current.saving && nowMillis() >= deadline
    }

    private fun publish() {
        if (selection == null) return
        val current = state.value
        val error = headers.state.value.error ?: source.state.value.error ?: target.state.value.error ?: commandFailure
        if (error?.deniesBoardAuthority() == true) {
            close()
            mutableState.value = state.value.copy(error = error)
            return
        }
        mutableState.value =
            current.copy(headers = headers.state.value, source = source.state.value, target = target.state.value, error = error)
        current.task?.let { task ->
            if (source.state.value.items
                    .any { it.id == task.id }
            ) {
                source.pin(setOf(task.id))
            }
        }
    }
}
