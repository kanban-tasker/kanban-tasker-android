package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListItemPositionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemMove
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.TaskListItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** One visible list's query window. It never writes a partial result to the complete list cache. */
internal class ListItemPaging(
    private val reader: ListReadRepository,
    private val positions: ListItemPositionRepository,
    private val scope: CoroutineScope,
    private val tagSource: ListTagItemSource? = null,
) {
    private val mutableState = MutableStateFlow(ListItemPagingState())
    val state = mutableState.asStateFlow()
    private var owner: CollectionOwner? = null
    private var query: ListItemPageQuery? = null
    private var generation = 0L
    private var job: Job? = null
    private var cursor: String? = null
    private var revision: String? = null
    private var refreshed = false
    private var anchorReset = false
    private var viewportItemId: Int? = null
    private val cursors = ListCursorHistory()
    private var forwardQuery: ListItemPageQuery? = null
    private val viewport = ListItemViewportRegistry()
    private var restoration: ListItemViewport? = null

    val viewportCheckpoint: ListItemViewport?
        get() = viewport.checkpoint(viewportAnchor)

    val viewportAnchor: Int?
        get() =
            viewportItemId ?: state.value.items
                .firstOrNull()
                ?.id

    init {
        scope.launch {
            reader.collectionOwner.collect { current ->
                if (owner != null && current != owner) close()
            }
        }
    }

    fun open(
        owner: CollectionOwner,
        query: ListItemPageQuery,
        checkpoint: ListItemViewport? = null,
    ) {
        close()
        this.owner = owner
        this.query = query
        restoration = checkpoint?.takeIf { it.matches(owner, query) }
        restoration?.let {
            revision = it.revision
            mutableState.value = ListItemPagingState(totalCount = it.totalCount, isAnchoredWindow = it.requestCursor != null)
        }
        restoration?.let { this.query = query.copy(anchorItemId = it.itemId, beforeItemId = null) }
        start(null)
    }

    fun close() {
        generation++
        job?.cancel()
        owner = null
        query = null
        cursor = null
        revision = null
        refreshed = false
        anchorReset = false
        viewportItemId = null
        cursors.clear()
        mutableState.value = ListItemPagingState()
        forwardQuery = null
        viewport.clear()
        restoration = null
    }

    fun rememberViewport(itemId: Int) {
        if (state.value.items.any { it.id == itemId }) viewportItemId = itemId
    }

    fun refresh(fromBeginning: Boolean = false) {
        val capturedOwner = owner ?: return
        val next = query ?: return
        val anchor = if (!fromBeginning) viewportItemId ?: next.anchorItemId else null
        open(capturedOwner, next.copy(anchorItemId = anchor, beforeItemId = null))
    }

    fun more() {
        val current = state.value
        if (current.canAdvance && current.hasMore) start(cursor, ListLoadDirection.LATER)
    }

    fun earlier() {
        val current = state.value
        if (!current.canAdvance || !current.hasEarlier) return

        start(null, ListLoadDirection.EARLIER)
    }

    fun move(
        itemId: Int,
        direction: Int,
    ) {
        val current = state.value
        val selectedQuery = query ?: return
        val capturedOwner = owner ?: return
        val version = revision ?: return
        if (tagSource != null || !canMove(current, selectedQuery, itemId, direction)) return
        val token = ++generation
        mutableState.value = current.copy(moving = true, error = null)
        job =
            scope.launch {
                val move = ListItemMove(selectedQuery.workspaceId, selectedQuery.listId, itemId, direction, version)
                val result = positions.step(capturedOwner, move)
                if (!owns(token, capturedOwner)) return@launch
                when (result) {
                    is Outcome.Success -> refresh()
                    is Outcome.Failure -> fail(result.error, true)
                }
            }
    }

    private fun start(
        next: String?,
        direction: ListLoadDirection = ListLoadDirection.INITIAL,
    ) {
        val token = generation
        val capturedOwner = owner ?: return
        val selected = itemRequestQuery(query ?: return, state.value, forwardQuery, direction, next)
        if (next == null) cursors.clear()
        mutableState.value = state.value.copy(loading = true, error = null)
        job = scope.launch { load(selected, next, token, capturedOwner, direction) }
    }

    private suspend fun load(
        selected: ListItemPageQuery,
        next: String?,
        token: Long,
        capturedOwner: CollectionOwner,
        direction: ListLoadDirection = ListLoadDirection.INITIAL,
    ) {
        if (!owns(token, capturedOwner)) return
        val result = tagSource?.read(capturedOwner, selected, next) ?: reader.items(capturedOwner, selected, next)
        if (!owns(token, capturedOwner)) return
        when (result) {
            is Outcome.Success -> apply(result.value, next, selected, direction)
            is Outcome.Failure -> recover(result.error, selected, token, capturedOwner)
        }
    }

    private suspend fun owns(
        token: Long,
        capturedOwner: CollectionOwner,
    ): Boolean {
        val transportOwner = reader.collectionOwner.first()
        return token == generation && capturedOwner == owner && capturedOwner == transportOwner
    }

    private fun apply(
        result: ListItemPage,
        requested: String?,
        selected: ListItemPageQuery,
        direction: ListLoadDirection,
    ) {
        val page = result.page
        val restoredItem = restoredListItem(restoration, selected, result, direction)
        if (restoration != null && restoredItem == null) {
            restoration = null
            fail(AppError.Conflict("Saved item position changed. Refresh tag groups."), true)
            return
        }
        val current = state.value
        if (!listVersionContinues(page.collectionVersion, revision, direction, page.nextCursor, cursors) ||
            !listPageAdvanced(current.items, page.items, page.nextCursor, direction, TaskListItem::id)
        ) {
            fail(AppError.Conflict("Items changed. Refresh this list."), true)
            return
        }
        val retained = retainListWindow(current.items, page.items, direction, viewportItemId, TaskListItem::id)
        if (retained == null) {
            mutableState.value = current.copy(loading = false)
            return
        }

        revision = page.collectionVersion
        cursor = if (direction == ListLoadDirection.EARLIER) null else page.nextCursor
        forwardQuery = if (direction == ListLoadDirection.EARLIER) null else selected
        cursor?.let(cursors::add)
        mutableState.value =
            loadedItemState(current, result, direction, retained, ListWindowRestoration(restoredItem, nextListPublication()))
        restoration = null
        viewport.record(
            result,
            ListItemViewport(requireNotNull(owner), selected, page.collectionVersion, requested, 0, state.value.totalCount),
        )
        viewport.retain(retained.rows.map(TaskListItem::id).toSet())
        if (restoredItem != null) viewportItemId = restoredItem
    }

    private suspend fun recover(
        error: AppError,
        selected: ListItemPageQuery,
        token: Long,
        capturedOwner: CollectionOwner,
    ) {
        if (!anchorReset && canResetListAnchor(error, selected.anchorItemId, selected.beforeItemId)) {
            anchorReset = true
            viewportItemId = null
            restoration = null
            cursor = null
            revision = null
            cursors.clear()
            viewport.clear()
            val unanchored = selected.copy(anchorItemId = null, beforeItemId = null)
            query = unanchored
            load(unanchored, null, token, capturedOwner)
            return
        }

        val stale = error is AppError.Conflict && error.code == "paging_collection_changed"
        if (stale && !refreshed && tagSource == null) {
            refreshed = true
            revision = null
            cursor = null
            cursors.clear()
            viewport.clear()
            val anchored = selected.copy(anchorItemId = viewportItemId ?: selected.anchorItemId, beforeItemId = null)
            query = anchored
            load(anchored, null, token, capturedOwner)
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
        if (denied) {
            cursor = null
            viewport.clear()
            restoration = null
        }
        val current = if (denied) ListItemPagingState() else state.value
        mutableState.value = current.copy(loading = false, moving = false, error = error, refreshRequired = refreshRequired)
    }
}

private fun loadedItemState(
    previous: ListItemPagingState,
    result: ListItemPage,
    direction: ListLoadDirection,
    retained: ListResultWindow<TaskListItem>,
    restoration: ListWindowRestoration,
): ListItemPagingState {
    val page = result.page
    val navigation =
        listWindowNavigation(
            ListWindowNavigation(previous.hasMore, previous.hasEarlier),
            retained,
            direction,
            ListWindowPage(page.nextCursor, page.totalCount, result.isAnchoredWindow),
        )
    return previous.copy(
        items = retained.rows,
        totalCount = page.totalCount ?: previous.totalCount,
        openCount = result.openCount ?: previous.openCount,
        completedCount = result.completedCount ?: previous.completedCount,
        loading = false,
        loaded = true,
        moving = false,
        hasMore = navigation.hasMore,
        hasEarlier = navigation.hasEarlier,
        windowLimitReached = false,
        refreshRequired = false,
        isAnchoredWindow = result.isAnchoredWindow || previous.isAnchoredWindow,
        error = null,
        restoredItemId = restoration.itemId ?: previous.restoredItemId,
        restoreGeneration = if (direction == ListLoadDirection.INITIAL) restoration.generation else previous.restoreGeneration,
        publication = nextListPublication(),
    )
}

private fun canMove(
    current: ListItemPagingState,
    selected: ListItemPageQuery,
    itemId: Int,
    direction: Int,
): Boolean =
    !current.loading &&
        !current.moving &&
        !current.refreshRequired &&
        selected.order == ListItemPageOrder.MANUAL &&
        (direction == -1 || direction == 1) &&
        current.items.any { it.id == itemId }

private fun restoredListItem(
    checkpoint: ListItemViewport?,
    query: ListItemPageQuery,
    result: ListItemPage,
    direction: ListLoadDirection,
): Int? {
    if (direction != ListLoadDirection.INITIAL) return null
    if (checkpoint != null) return checkpoint.restoredItem(result)

    return query.anchorItemId?.takeIf { id -> result.isAnchoredWindow && result.page.items.any { it.id == id } }
}

private fun itemRequestQuery(
    query: ListItemPageQuery,
    state: ListItemPagingState,
    forward: ListItemPageQuery?,
    direction: ListLoadDirection,
    cursor: String?,
): ListItemPageQuery =
    when (direction) {
        ListLoadDirection.INITIAL -> query
        ListLoadDirection.EARLIER -> query.copy(anchorItemId = null, beforeItemId = state.items.firstOrNull()?.id)
        ListLoadDirection.LATER ->
            if (cursor != null) {
                forward ?: query
            } else {
                query.copy(
                    anchorItemId = state.items.lastOrNull()?.id,
                    beforeItemId = null,
                )
            }
    }
