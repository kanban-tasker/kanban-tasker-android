package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.model.ListCardPageQuery
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class ListCardPaging(
    private val reader: ListReadRepository,
    private val workspaceIds: Flow<Int?>,
    private val scope: CoroutineScope,
    private val scopeChanged: (ListReadScope?) -> Unit,
) {
    private val mutableState = MutableStateFlow(ListCardPagingState())
    val state = mutableState.asStateFlow()
    var currentScope: ListReadScope? = null
        private set
    private var query: ListCardPageQuery? = null
    private var generation = 0L
    private var job: Job? = null
    private var cursor: String? = null
    private var revision: String? = null
    private var refreshed = false
    private var anchorReset = false
    private var viewportListId: Int? = null
    private val cursors = ListCursorHistory()
    private var forwardQuery: ListCardPageQuery? = null
    val scopeObservation =
        scope.launch(start = CoroutineStart.LAZY) {
            combine(reader.collectionOwner, workspaceIds) { owner, workspace ->
                if (owner == null || workspace == null) null else ListReadScope(owner, workspace)
            }.distinctUntilChanged().collect { next ->
                currentScope = next
                reset(next?.let { ListCardPageQuery(it.workspaceId) }, loadImmediately = false)
                val token = generation
                scopeChanged(next)
                if (next != null && token == generation) start(null)
            }
        }

    fun filter(
        text: String,
        includeCompleted: Boolean,
        order: ListItemPageOrder,
    ) {
        val current = query ?: return
        val next = current.copy(query = text, includeCompleted = includeCompleted, order = order, anchorListId = null)
        if (next != current) reset(next)
    }

    fun rememberViewport(listId: Int) {
        if (state.value.items.any { it.id == listId }) viewportListId = listId
    }

    fun refresh() = reset(query?.copy(anchorListId = viewportListId ?: query?.anchorListId))

    fun more() {
        val current = state.value
        if (!current.canAdvance || !current.hasMore) return

        start(cursor, ListLoadDirection.LATER)
    }

    fun earlier() {
        val current = state.value
        if (!current.canAdvance || !current.hasEarlier) return

        start(null, ListLoadDirection.EARLIER)
    }

    private fun reset(
        next: ListCardPageQuery?,
        loadImmediately: Boolean = true,
    ) {
        generation++
        job?.cancel()
        query = next
        cursor = null
        forwardQuery = null
        revision = null
        refreshed = false
        anchorReset = false
        viewportListId = next?.anchorListId
        cursors.clear()
        mutableState.value = ListCardPagingState()
        if (loadImmediately && currentScope != null && next != null) start(null)
    }

    private fun start(
        next: String?,
        direction: ListLoadDirection = ListLoadDirection.INITIAL,
    ) {
        val owned = currentScope ?: return
        val selected = requestQuery(direction, next) ?: return
        if (selected.query.trim().length > 500) {
            fail(AppError.Validation("Item search must be 500 characters or fewer."), true)
            return
        }
        val token = generation
        if (next == null) cursors.clear()
        mutableState.value = state.value.copy(loading = true, error = null)
        job = scope.launch { load(owned, selected, next, token, direction) }
    }

    private fun requestQuery(
        direction: ListLoadDirection,
        next: String?,
    ): ListCardPageQuery? {
        val selected = query ?: return null

        return when (direction) {
            ListLoadDirection.INITIAL -> selected
            ListLoadDirection.EARLIER ->
                selected.copy(
                    anchorListId = null,
                    beforeListId =
                        state.value.items
                            .firstOrNull()
                            ?.id,
                )
            ListLoadDirection.LATER ->
                if (next != null) {
                    forwardQuery ?: selected
                } else {
                    selected.copy(
                        anchorListId =
                            state.value.items
                                .lastOrNull()
                                ?.id,
                        beforeListId = null,
                    )
                }
        }
    }

    private suspend fun load(
        owned: ListReadScope,
        selected: ListCardPageQuery,
        next: String?,
        token: Long,
        direction: ListLoadDirection = ListLoadDirection.INITIAL,
    ) {
        if (!owns(owned, token)) return
        val result = reader.cards(owned.owner, selected, next)
        if (!owns(owned, token)) return
        when (result) {
            is Outcome.Success -> apply(result.value, selected, direction)
            is Outcome.Failure -> recover(result.error, owned, selected, token)
        }
    }

    private suspend fun owns(
        owned: ListReadScope,
        token: Long,
    ): Boolean {
        val transportOwner = reader.collectionOwner.first()
        return token == generation && owned == currentScope && owned.owner == transportOwner
    }

    private fun apply(
        result: ListCatalogPage,
        selected: ListCardPageQuery,
        direction: ListLoadDirection,
    ) {
        val page = result.page
        val current = state.value
        if (!listVersionContinues(page.collectionVersion, revision, direction, page.nextCursor, cursors) ||
            !listPageAdvanced(current.items, page.items, page.nextCursor, direction, ListCatalogItem::id)
        ) {
            fail(AppError.Conflict("Lists changed. Refresh to continue."), true)
            return
        }
        val retained = retainListWindow(current.items, page.items, direction, viewportListId, ListCatalogItem::id)
        if (retained == null) {
            mutableState.value = current.copy(loading = false)
            return
        }

        revision = page.collectionVersion
        cursor = if (direction == ListLoadDirection.EARLIER) null else page.nextCursor
        forwardQuery = if (direction == ListLoadDirection.EARLIER) null else selected
        cursor?.let(cursors::add)
        val navigation =
            listWindowNavigation(
                ListWindowNavigation(current.hasMore, current.hasEarlier),
                retained,
                direction,
                ListWindowPage(page.nextCursor, page.totalCount, result.isAnchoredWindow),
            )
        val loaded = loadedCardState(current, result, retained, navigation)
        mutableState.value =
            if (direction == ListLoadDirection.INITIAL) {
                loaded.copy(restoreListId = query?.anchorListId, restoreGeneration = generation)
            } else {
                loaded
            }
    }

    private suspend fun recover(
        error: AppError,
        owned: ListReadScope,
        selected: ListCardPageQuery,
        token: Long,
    ) {
        if (!anchorReset && canResetListAnchor(error, selected.anchorListId, selected.beforeListId)) {
            anchorReset = true
            viewportListId = null
            cursor = null
            revision = null
            cursors.clear()
            val unanchored = selected.copy(anchorListId = null, beforeListId = null)
            query = unanchored
            load(owned, unanchored, null, token)
            return
        }

        val stale = error is AppError.Conflict && error.code == "paging_collection_changed"
        if (stale && !refreshed) {
            refreshed = true
            revision = null
            cursor = null
            cursors.clear()
            val anchored = selected.copy(anchorListId = viewportListId ?: selected.anchorListId, beforeListId = null)
            query = anchored
            load(owned, anchored, null, token)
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
        if (denied) cursor = null
        val current = if (denied) ListCardPagingState() else state.value
        mutableState.value = current.copy(loading = false, error = error, refreshRequired = refreshRequired)
    }
}

private fun loadedCardState(
    previous: ListCardPagingState,
    result: ListCatalogPage,
    retained: ListResultWindow<ListCatalogItem>,
    navigation: ListWindowNavigation,
): ListCardPagingState =
    previous.copy(
        items = retained.rows,
        totalCount = result.page.totalCount ?: previous.totalCount,
        matchedItemCount = result.matchedItemCount ?: previous.matchedItemCount,
        loading = false,
        loaded = true,
        hasMore = navigation.hasMore,
        hasEarlier = navigation.hasEarlier,
        windowLimitReached = false,
        error = null,
        refreshRequired = false,
        isAnchoredWindow = result.isAnchoredWindow || previous.isAnchoredWindow,
        publication = nextListPublication(),
    )
