package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal class BoardCatalogPaging(
    private val repository: BoardCatalogRepository,
    workspaceIds: Flow<Int?>,
    private val scope: CoroutineScope,
    private val scopeChanged: (BoardCatalogScope?) -> Unit,
) {
    private val mutableState = MutableStateFlow(BoardCatalogState())
    val state = mutableState.asStateFlow()
    var currentScope: BoardCatalogScope? = null
        private set
    private var generation = 0L
    private var restoreGeneration = 0L
    private var job: Job? = null
    private var version: String? = null
    private var refreshed = false
    private var viewport: BoardCatalogViewport? = null
    private var requestedViewport: BoardCatalogViewport? = null
    private val cursors = mutableSetOf<String>()

    init {
        scope.launch {
            combine(repository.collectionOwner, workspaceIds) { owner, workspaceId ->
                if (owner == null || workspaceId == null) null else BoardCatalogScope(owner, workspaceId)
            }.distinctUntilChanged().collect { next ->
                currentScope = next
                scopeChanged(next)
                reset("")
            }
        }
    }

    fun search(query: String) {
        val bounded = query.take(MAX_QUERY_LENGTH)
        if (bounded != state.value.query) reset(bounded)
    }

    fun refresh(excludingBoardId: Int? = null) {
        val anchor = (viewport ?: requestedViewport)?.takeUnless { it.boardId == excludingBoardId }
        reset(state.value.query, anchor)
    }

    fun beginning() = reset(state.value.query)

    fun rejectContent(error: AppError) {
        generation++
        job?.cancel()
        fail(error, false)
    }

    fun rememberViewport(next: BoardCatalogViewport) {
        if (!state.value.loading && state.value.items.any { it.id == next.boardId }) viewport = next
    }

    fun loadMore() {
        val current = state.value
        if (!current.loading && !current.refreshRequired && current.error == null) current.nextCursor?.let(::start)
    }

    private fun reset(
        query: String,
        anchor: BoardCatalogViewport? = null,
    ) {
        generation++
        job?.cancel()
        version = null
        refreshed = false
        viewport = anchor
        requestedViewport = anchor
        cursors.clear()
        mutableState.value =
            BoardCatalogState(
                workspaceId = currentScope?.workspaceId,
                query = query,
                loading = currentScope != null,
                isAnchoredWindow = anchor != null,
                readerGeneration = generation,
            )
        if (currentScope != null) start(null)
    }

    private fun start(cursor: String?) {
        val captured = generation
        mutableState.value = state.value.copy(loading = true, error = null)
        job = scope.launch { load(cursor, captured) }
    }

    private suspend fun load(
        cursor: String?,
        captured: Long,
    ) {
        val owned = currentScope ?: return
        val result =
            repository.page(
                owned.workspaceId,
                state.value.query,
                cursor,
                anchorBoardId = requestedViewport?.boardId,
                expectedOwner = owned.owner,
            )
        if (captured != generation || owned != currentScope) return
        when (result) {
            is Outcome.Success -> apply(result.value, cursor)
            is Outcome.Failure -> recover(result.error, captured)
        }
    }

    private fun apply(
        result: BoardCatalogPage,
        cursor: String?,
    ) {
        val page = result.page
        if (!canAdvance(page.collectionVersion, page.nextCursor, cursor)) return
        page.nextCursor?.let(cursors::add)
        version = page.collectionVersion
        val current = state.value
        val items = if (cursor == null) page.items else current.items + page.items
        mutableState.value =
            current.copy(
                items = items.distinctBy(BoardCatalogItem::id),
                loading = false,
                totalCount = if (cursor == null) page.totalCount else current.totalCount,
                allBoardCount = if (cursor == null) result.completeBoardCount() else current.allBoardCount,
                nextCursor = page.nextCursor,
                error = null,
                refreshRequired = false,
                isAnchoredWindow = result.isAnchoredWindow,
                anchorMissing = false,
                restoreViewport = if (cursor == null) requestedViewport else current.restoreViewport,
                restoreGeneration = if (cursor == null) ++restoreGeneration else current.restoreGeneration,
            )
    }

    private fun canAdvance(
        responseVersion: String,
        nextCursor: String?,
        cursor: String?,
    ): Boolean {
        if (cursor != null && version != responseVersion) {
            fail(AppError.Conflict("Boards changed. Refresh the list."), true)
            return false
        }
        if (nextCursor?.let { it in cursors } == true) {
            fail(AppError.Conflict("The board page could not advance. Refresh the list."), true)
            return false
        }
        return true
    }

    private suspend fun recover(
        error: AppError,
        captured: Long,
    ) {
        val stale = error is AppError.Conflict && error.code == "paging_collection_changed"
        if (stale && !refreshed) {
            refreshed = true
            version = null
            cursors.clear()
            requestedViewport = viewport ?: requestedViewport
            load(null, captured)
        } else {
            fail(error, stale || error is AppError.Validation)
        }
    }

    private fun fail(
        error: AppError,
        refreshRequired: Boolean,
    ) {
        val denied =
            error is AppError.Access || error is AppError.Authentication || error is AppError.NotFound || error is AppError.FeatureDenied
        val current =
            if (denied) BoardCatalogState(workspaceId = currentScope?.workspaceId, query = state.value.query) else state.value
        mutableState.value =
            current.copy(
                loading = false,
                error = error,
                refreshRequired = refreshRequired,
                anchorMissing = error is AppError.NotFound && requestedViewport != null,
            )
    }
}

private fun BoardCatalogPage.completeBoardCount(): Int? {
    val active = activeCount ?: return null
    val archived = archivedCount ?: return null
    return (active.toLong() + archived).takeIf { it <= Int.MAX_VALUE }?.toInt()
}

private const val MAX_QUERY_LENGTH = 500
