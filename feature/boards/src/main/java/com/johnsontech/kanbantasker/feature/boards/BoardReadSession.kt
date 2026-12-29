package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.Board
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Coordinates the real route's metadata, reversible headers and currently composed task actors. */
internal class BoardReadSession(
    private val catalog: BoardCatalogRepository,
    columns: BoardColumnPageRepository,
    tasks: BoardTaskPageRepository,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutableState = MutableStateFlow(BoardReadState())
    val state = mutableState.asStateFlow()
    val headers = BoardHeaderWindow(columns, scope, nowMillis)
    val windows = BoardTaskWindows(tasks, scope, nowMillis)
    private var selection: BoardTaskWindowSelection? = null
    private var metadataJob: Job? = null
    private var metadataFailure: AppError? = null
    private var metadataDeadline = 0L
    private var visible = emptySet<Int>()
    private var projectingMove = false

    init {
        scope.launch {
            catalog.collectionOwner.collect { owner ->
                if (selection != null && selection?.owner != owner) close()
            }
        }
        scope.launch { headers.state.collect { publish() } }
        scope.launch { windows.state.collect { publish() } }
    }

    fun open(next: BoardTaskWindowSelection) {
        close()
        selection = next
        val token = state.value.generation
        mutableState.value = state.value.copy(loading = true)
        metadataJob = scope.launch { loadMetadata(next, token) }
    }

    fun close() {
        selection = null
        metadataJob?.cancel()
        metadataJob = null
        visible = emptySet()
        metadataFailure = null
        metadataDeadline = 0L
        headers.close()
        windows.close()
        mutableState.value = BoardReadState(generation = state.value.generation + 1)
    }

    fun setVisible(
        columnIds: Set<Int>,
        token: Long,
    ): Boolean {
        require(columnIds.size <= BoardTaskWindows.MAX_COLUMNS && columnIds.all { it > 0 })
        val current = selection ?: return false
        if (state.value.generation != token || (nowMillis() < retryDeadline() && !visible.containsAll(columnIds))) return false
        val available =
            headers.state.value.items
                .map { it.column.id }
                .toSet()
        if (state.value.board == null || !available.containsAll(columnIds)) return false
        visible = columnIds.toSet()
        headers.pin(visible)
        windows.activate(current, visible)
        publish()
        return true
    }

    fun refresh() {
        val captured = selection ?: return
        if (state.value.loading || nowMillis() < retryDeadline()) return
        metadataJob?.cancel()
        val token = state.value.generation + 1
        mutableState.value = state.value.copy(loading = true, error = null, generation = token)
        metadataJob = scope.launch { loadMetadata(captured, token) }
    }

    fun acknowledgeMove(
        sourceColumnId: Int,
        confirmed: BoardCommittedMove,
    ): Boolean {
        val captured = selection ?: return false
        val next = BoardHeaderMoveProjection.create(headers.state.value, sourceColumnId, confirmed) ?: return false
        projectingMove = true
        val accepted =
            try {
                windows.acknowledgeMove(captured, sourceColumnId, confirmed.intent, confirmed.receipt).also { applied ->
                    if (applied) headers.applyMove(next)
                }
            } finally {
                projectingMove = false
            }
        publish()
        return accepted
    }

    private suspend fun loadMetadata(
        captured: BoardTaskWindowSelection,
        token: Long,
    ) {
        if (!owns(captured, token)) return
        val result = catalog.metadata(captured.workspaceId, captured.boardId, captured.owner)
        if (!owns(captured, token)) return
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success -> acceptMetadata(captured, result.value)
        }
    }

    private fun acceptMetadata(
        captured: BoardTaskWindowSelection,
        board: Board,
    ) {
        if (board.id != captured.boardId || board.workspaceId != captured.workspaceId || board.tasks.isNotEmpty()) {
            fail(AppError.Unexpected("The board metadata did not match this selection."))
        } else {
            val initial = state.value.board == null
            metadataFailure = null
            metadataDeadline = 0L
            mutableState.value = state.value.copy(board = board, error = null, owner = captured.owner)
            if (initial) {
                headers.open(BoardHeaderSelection(captured.owner, captured.workspaceId, captured.boardId, captured.filters))
            } else {
                headers.refresh()
                windows.state.value.columns
                    .forEach { (id, entry) -> windows.refresh(id, entry.token) }
            }
            mutableState.value = state.value.copy(loading = false)
            publish()
        }
    }

    private fun publish() {
        if (projectingMove || selection == null || state.value.board == null) return
        val error = metadataFailure ?: windows.state.value.error ?: headers.state.value.error
        if (error?.deniesBoardAuthority() == true) {
            fail(requireNotNull(error))
        } else {
            mutableState.value =
                state.value.copy(
                    headers = headers.state.value,
                    tasks = windows.state.value,
                    error = error,
                    retryNotBeforeMillis = retryDeadline(),
                )
        }
    }

    private fun fail(error: AppError) {
        if (error.deniesBoardAuthority()) close()
        metadataFailure = error
        if (error is AppError.RateLimited) metadataDeadline = nowMillis() + error.retryAfterMillis.coerceAtLeast(0)
        mutableState.value = state.value.copy(loading = false, error = error, retryNotBeforeMillis = retryDeadline())
    }

    private fun retryDeadline(): Long =
        maxOf(
            metadataDeadline,
            headers.state.value.retryNotBeforeMillis,
            windows.state.value.columns.values
                .maxOfOrNull { it.window.retryNotBeforeMillis } ?: 0L,
        )

    private suspend fun owns(
        captured: BoardTaskWindowSelection,
        token: Long,
    ): Boolean = selection == captured && state.value.generation == token && catalog.collectionOwner.first() == captured.owner
}
