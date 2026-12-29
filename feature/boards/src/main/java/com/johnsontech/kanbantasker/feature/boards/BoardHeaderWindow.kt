package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummaryPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Owned reversible task-free headers. It never enumerates tasks or installs a partial Room snapshot. */
internal class BoardHeaderWindow(
    private val reader: BoardColumnPageRepository,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutableState = MutableStateFlow(BoardHeaderWindowState())
    val state = mutableState.asStateFlow()
    private val recovery = BoardHeaderWindowRecovery(reader)
    private var selection: BoardHeaderSelection? = null
    private var generation = 0L
    private var job: Job? = null
    private var cursor: String? = null
    private var anchor: Int? = null
    private var protection = BoardHeaderProtection()

    init {
        scope.launch { reader.collectionOwner.collect { owner -> if (selection != null && owner != selection?.owner) close() } }
    }

    fun open(next: BoardHeaderSelection) {
        require(next.workspaceId > 0 && next.boardId > 0)
        require(next.filters.cursor == null && next.filters.beforeColumnId == null)
        close()
        selection = next.copy(filters = next.filters.copy(anchorColumnId = null))
        anchor = next.filters.anchorColumnId
        start(false)
    }

    fun close() {
        generation++
        job?.cancel()
        job = null
        selection = null
        cursor = null
        anchor = null
        protection = BoardHeaderProtection()
        mutableState.value = BoardHeaderWindowState()
    }

    fun rememberViewport(
        columnId: Int,
        offset: Int,
    ) {
        if (state.value.items.any { it.column.id == columnId }) {
            protection = protection.copy(viewport = BoardHeaderViewport(columnId, offset.coerceAtLeast(0)))
        }
    }

    fun pin(columnIds: Set<Int>) {
        require(columnIds.size <= BoardHeaderWindowPlan.LIMIT && columnIds.all { it > 0 })
        require(columnIds.all { id -> state.value.items.any { it.column.id == id } })
        if (protection.pins == columnIds) return
        protection = protection.copy(pins = columnIds.toSet())
        mutableState.value = state.value.copy(interactionVersion = state.value.interactionVersion + 1)
    }

    fun read(preceding: Boolean) {
        val available = if (preceding) state.value.hasEarlier && state.value.items.isNotEmpty() else state.value.hasMore
        if (available && state.value.error == null) start(preceding)
    }

    fun applyMove(next: BoardHeaderWindowState) {
        generation++
        job?.cancel()
        cursor = null
        anchor =
            next.items
                .lastOrNull()
                ?.column
                ?.id
        mutableState.value = next
    }

    fun refresh() {
        if (!canRead) return
        val captured = selection ?: return
        val token = generation
        mutableState.value = state.value.copy(loading = true, error = null)
        job = scope.launch { recover(captured, token) }
    }

    private val canRead: Boolean
        get() = !state.value.loading && nowMillis() >= state.value.retryNotBeforeMillis

    private fun start(preceding: Boolean) {
        if (!canRead) return
        val captured = selection ?: return
        val before =
            if (preceding) {
                state.value.items
                    .first()
                    .column.id
            } else {
                null
            }
        val request =
            captured.filters.copy(
                cursor = if (preceding) null else cursor,
                anchorColumnId = if (preceding) null else anchor,
                beforeColumnId = before,
            )
        val token = generation
        mutableState.value = state.value.copy(loading = true, error = null)
        job = scope.launch { load(captured, request, token) }
    }

    private suspend fun load(
        captured: BoardHeaderSelection,
        request: BoardColumnPageQuery,
        token: Long,
    ) {
        if (!owns(captured, token)) return
        val result = reader.page(captured.workspaceId, captured.boardId, request, captured.owner)
        if (!owns(captured, token)) return
        when (result) {
            is Outcome.Success -> {
                val version = state.value.collectionVersion
                if (version != null && version != result.value.page.collectionVersion) {
                    recover(captured, token)
                } else {
                    apply(result.value, request)
                }
            }
            is Outcome.Failure -> {
                val error = result.error
                if (error is AppError.Conflict && error.code == "paging_collection_changed") {
                    recover(captured, token)
                } else {
                    fail(error)
                }
            }
        }
    }

    private fun apply(
        result: BoardColumnSummaryPage,
        request: BoardColumnPageQuery,
    ) {
        when (val planned = BoardHeaderWindowPlan.create(state.value, result, request, protection)) {
            is Outcome.Failure -> fail(planned.error)
            is Outcome.Success -> {
                val next = planned.value
                if (next == null) {
                    mutableState.value = state.value.copy(loading = false, readVersion = state.value.readVersion + 1)
                } else {
                    val combinedTail =
                        if (request.beforeColumnId != null) {
                            state.value.items.lastOrNull() ?: result.page.items.lastOrNull()
                        } else {
                            result.page.items.lastOrNull() ?: state.value.items.lastOrNull()
                        }
                    val clippedTail =
                        next.items
                            .lastOrNull()
                            ?.column
                            ?.id != combinedTail?.column?.id
                    if (clippedTail) {
                        cursor = null
                        anchor =
                            next.items
                                .lastOrNull()
                                ?.column
                                ?.id
                    } else if (request.beforeColumnId == null) {
                        cursor = result.page.nextCursor
                    }
                    mutableState.value = next.copy(readVersion = state.value.readVersion + 1)
                }
            }
        }
    }

    private suspend fun recover(
        captured: BoardHeaderSelection,
        token: Long,
    ) {
        // For a complete small collection, a former first column may now follow
        // another column after reordering. Seeking from it would omit that column.
        val origin =
            if (completeCollection) {
                null
            } else {
                state.value.items
                    .firstOrNull()
                    ?.column
                    ?.id ?: anchor
            }
        val request = captured.filters.copy(anchorColumnId = origin)
        val result =
            recovery.read(
                captured,
                request,
                state.value.items.size
                    .coerceAtLeast(50),
            ) { owns(captured, token) } ?: return
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success -> {
                val rows = result.value.page.items
                val required = protection.pins + listOfNotNull(protection.viewport?.columnId)
                if (!rows.map { it.column.id }.toSet().containsAll(required)) {
                    fail(AppError.Conflict("Visible columns could not be reconciled. Their previous window is retained."))
                } else {
                    cursor = result.value.page.nextCursor
                    anchor = origin
                    mutableState.value =
                        state.value.copy(
                            items = rows,
                            totalCount =
                                result.value.page.totalCount
                                    ?.toLong(),
                            matchedTaskCount = result.value.matchedTaskCount,
                            collectionVersion = result.value.page.collectionVersion,
                            loaded = true,
                            loading = false,
                            hasEarlier = origin != null,
                            hasMore = cursor != null,
                            error = null,
                            readVersion = state.value.readVersion + 1,
                        )
                }
            }
        }
    }

    private val completeCollection: Boolean
        get() =
            !state.value.hasEarlier &&
                !state.value.hasMore &&
                state.value.items.size
                    .toLong() == state.value.totalCount

    private fun fail(error: AppError) {
        if (error.deniesBoardAuthority()) {
            close()
            mutableState.value = BoardHeaderWindowState(error = error)
        } else {
            val deadline =
                if (error is AppError.RateLimited) {
                    nowMillis() + error.retryAfterMillis.coerceAtLeast(0)
                } else {
                    state.value.retryNotBeforeMillis
                }
            mutableState.value = state.value.copy(loading = false, error = error, retryNotBeforeMillis = deadline)
        }
    }

    private suspend fun owns(
        captured: BoardHeaderSelection,
        token: Long,
    ): Boolean = token == generation && captured == selection && reader.collectionOwner.first() == captured.owner
}
