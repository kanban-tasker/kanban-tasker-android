package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Column-local summary window. It never hydrates a complete board, writes Room or replays a move. */
internal class BoardTaskWindowController(
    private val reader: BoardTaskPageRepository,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long = { System.nanoTime() / NANOS_PER_MILLI },
) {
    private val mutableState = MutableStateFlow(BoardTaskWindowState())
    private val recovery = BoardTaskWindowRecovery(reader)
    val state = mutableState.asStateFlow()
    private var owner: CollectionOwner? = null
    private var workspaceId = 0
    private var query: BoardTaskPageQuery? = null
    private var cursor: String? = null
    private var forwardAnchor: Int? = null
    private var generation = 0L
    private var job: Job? = null
    private var viewport: BoardTaskViewport? = null
    private var pins: Set<Int> = emptySet()
    private val ownerObservation: Job
    val moveContext get() = BoardTaskWindowMoveContext(query, state.value, viewport, pins.toSet())

    init {
        ownerObservation =
            scope.launch {
                reader.collectionOwner.collect { current -> if (owner != null && current != owner) close() }
            }
    }

    fun open(
        owner: CollectionOwner,
        workspaceId: Int,
        query: BoardTaskPageQuery,
    ) {
        require(workspaceId > 0 && query.cursor == null && query.beforeTaskId == null)
        close()
        this.owner = owner
        this.workspaceId = workspaceId
        this.query = query.copy(anchorTaskId = null)
        forwardAnchor = query.anchorTaskId
        start(false)
    }

    fun close() {
        generation++
        job?.cancel()
        job = null
        owner = null
        query = null
        cursor = null
        forwardAnchor = null
        viewport = null
        pins = emptySet()
        mutableState.value = BoardTaskWindowState()
    }

    fun dispose() {
        close()
        ownerObservation.cancel()
    }

    fun rememberViewport(
        taskId: Int,
        offset: Int,
    ) {
        if (state.value.items.any { it.id == taskId }) viewport = BoardTaskViewport(taskId, offset.coerceAtLeast(0))
    }

    fun pin(taskIds: Set<Int>) {
        require(taskIds.size <= BoardTaskWindowRetention.LIMIT)
        if (taskIds == pins) return
        pins = taskIds.toSet()
        mutableState.value = state.value.copy(interactionVersion = state.value.interactionVersion + 1)
    }

    fun read(preceding: Boolean) {
        val available = if (preceding) state.value.hasEarlier && state.value.items.isNotEmpty() else state.value.hasMore
        if (available) start(preceding)
    }

    fun refresh() {
        if (!state.value.canRead(nowMillis())) return
        val captured = owner ?: return
        val selected = query ?: return
        val token = generation
        mutableState.value = state.value.copy(loading = true, error = null, interactionVersion = state.value.interactionVersion + 1)
        job = scope.launch { recover(selected, token, captured) }
    }

    fun applyMove(planned: BoardTaskWindowState) {
        generation++
        job?.cancel()
        job = null
        // Old cursors belong to the pre-move revision. Resume only from a real retained ID.
        cursor = null
        forwardAnchor = planned.items.lastOrNull()?.id
        mutableState.value = planned
    }

    private fun start(preceding: Boolean) {
        if (!state.value.canRead(nowMillis())) return
        val captured = owner ?: return
        val selected = query ?: return
        val before =
            if (preceding) {
                state.value.items
                    .first()
                    .id
            } else {
                null
            }
        val request =
            selected.copy(
                cursor = if (preceding) null else cursor,
                anchorTaskId = if (preceding) null else forwardAnchor,
                beforeTaskId = before,
            )
        val token = generation
        mutableState.value = state.value.copy(loading = true, error = null)
        job = scope.launch { load(request, preceding, token, captured) }
    }

    private suspend fun load(
        request: BoardTaskPageQuery,
        preceding: Boolean,
        token: Long,
        captured: CollectionOwner,
    ) {
        if (!reader.owns(captured, token, { generation }, { owner })) return
        val result = reader.page(workspaceId, request, captured)
        if (!reader.owns(captured, token, { generation }, { owner })) return
        when (result) {
            is Outcome.Success -> {
                val version = state.value.collectionVersion
                if (version != null && version != result.value.page.collectionVersion) {
                    recover(requireNotNull(query), token, captured)
                } else {
                    applyPage(result.value, request, preceding)
                }
            }
            is Outcome.Failure -> {
                val error = result.error
                if (error.isMissingBoardTaskAnchor(request)) {
                    // A moved/deleted bookmark is not a missing board. One fresh owned read
                    // checks current access and resets the window without replaying a mutation.
                    recover(requireNotNull(query), token, captured, fromHead = true)
                } else if (requiresAnchorRecovery(error, request)) {
                    recover(
                        requireNotNull(query),
                        token,
                        captured,
                        rearmContinuation = error is AppError.Validation,
                    )
                } else {
                    fail(error)
                }
            }
        }
    }

    private fun applyPage(
        result: BoardTaskSummaryPage,
        request: BoardTaskPageQuery,
        preceding: Boolean,
    ) {
        val planned = BoardTaskWindowPagePlan.create(state.value, result, BoardTaskWindowRead(request, preceding), viewport, pins)
        when (planned) {
            is Outcome.Failure -> fail(planned.error)
            is Outcome.Success -> {
                val plan = planned.value
                if (plan == null) {
                    mutableState.value = state.value.copy(loading = false)
                } else {
                    if (plan.clippedTail) {
                        cursor = null
                        forwardAnchor = plan.rows.lastOrNull()?.id
                    } else if (!preceding) {
                        cursor = result.page.nextCursor
                    }
                    mutableState.value = state.value.publish(plan.rows, result, plan.earlier, plan.more, viewport)
                }
            }
        }
    }

    private suspend fun recover(
        selected: BoardTaskPageQuery,
        token: Long,
        captured: CollectionOwner,
        rearmContinuation: Boolean = false,
        fromHead: Boolean = false,
    ) {
        val original = state.value
        // Refresh a known head from the head, so insertions/reorders above it remain visible.
        val origin = original.recoveryAnchor(fromHead, forwardAnchor)
        val result =
            recovery.readPreserving(
                workspaceId,
                selected.copy(anchorTaskId = origin),
                captured,
                original.items.size,
                BoardTaskRecoveryGuard(
                    owns = { reader.owns(captured, token, { generation }, { owner }) },
                    protectedIds = { state.value.protectedIds(viewport, pins) },
                ),
            ) ?: return
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success -> {
                val recovered = result.value
                cursor = recovered.nextCursor
                forwardAnchor =
                    recovered.rows
                        .firstOrNull()
                        ?.id
                        .takeIf { recovered.firstPage.isAnchoredWindow }
                val earlier = recovered.firstPage.isAnchoredWindow && recovered.firstPage.page.totalCount != recovered.rows.size
                val refreshed = state.value.publish(recovered.rows, recovered.firstPage, earlier, cursor != null, viewport)
                // A fresh cursor rearms an otherwise identical visible edge once.
                mutableState.value =
                    if (rearmContinuation) {
                        refreshed.copy(interactionVersion = refreshed.interactionVersion + 1)
                    } else {
                        refreshed
                    }
            }
        }
    }

    private fun fail(error: AppError) {
        val current = state.value
        val terminal =
            error is AppError.Authentication || error is AppError.Access || error is AppError.NotFound || error is AppError.FeatureDenied
        val deadline =
            if (error is AppError.RateLimited) {
                nowMillis() +
                    error.retryAfterMillis.coerceAtLeast(
                        0,
                    )
            } else {
                current.retryNotBeforeMillis
            }
        if (terminal) {
            close()
            mutableState.value = BoardTaskWindowState(error = error)
            return
        }
        mutableState.value = current.copy(loading = false, error = error, retryNotBeforeMillis = deadline)
    }
}

private fun requiresAnchorRecovery(
    error: AppError,
    request: BoardTaskPageQuery,
): Boolean =
    (error is AppError.Conflict && error.code == "paging_collection_changed") ||
        (request.cursor != null && error is AppError.Validation && error.code == "paging_cursor_invalid")

private const val NANOS_PER_MILLI = 1_000_000L

internal fun BoardTaskWindowController.more() = read(false)

internal fun BoardTaskWindowController.previous() = read(true)

private suspend fun BoardTaskPageRepository.owns(
    captured: CollectionOwner,
    token: Long,
    currentGeneration: () -> Long,
    currentOwner: () -> CollectionOwner?,
): Boolean = collectionOwner.first() == captured && currentGeneration() == token && currentOwner() == captured

internal fun AppError.isMissingBoardTaskAnchor(request: BoardTaskPageQuery): Boolean =
    this is AppError.NotFound && (request.anchorTaskId != null || request.beforeTaskId != null)
