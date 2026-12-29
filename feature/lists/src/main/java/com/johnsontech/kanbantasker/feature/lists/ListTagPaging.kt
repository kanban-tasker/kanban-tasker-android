package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListTagReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupPage
import com.johnsontech.kanbantasker.core.model.ListTagGroupSeek
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Reads group headers only. Item windows are requested by their visible rows, not eagerly here. */
internal class ListTagPaging(
    private val reader: ListTagReadRepository,
    private val owners: ListReadRepository,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(ListTagPagingState())
    val state = mutableState.asStateFlow()
    private var owner: CollectionOwner? = null
    private var query: ListItemPageQuery? = null
    private var generation = 0L
    private var job: Job? = null
    private var cursor: String? = null
    private var revision: String? = null
    private var refreshed = false
    private val cursors = ListCursorHistory()
    private var forwardSeek = ListTagGroupSeek()
    private val viewport = ListTagViewportRegistry()
    private var restoration: ListTagViewport? = null

    val viewportCheckpoint: ListTagViewport?
        get() = viewport.checkpoint

    val viewportGroup: ListTagGroupKey?
        get() = viewport.selectedKey

    fun rememberViewport(key: ListTagGroupKey) = viewport.remember(key)

    init {
        scope.launch { owners.collectionOwner.collect { if (owner != null && owner != it) close() } }
    }

    fun open(
        owner: CollectionOwner,
        query: ListItemPageQuery,
        checkpoint: ListTagViewport? = null,
    ) {
        close()
        this.owner = owner
        this.query = query
        restoration = checkpoint?.takeIf { it.matches(owner, query) }
        restoration?.let {
            revision = it.revision
            mutableState.value =
                ListTagPagingState(
                    groupCount = it.counts.groups,
                    uniqueItemCount = it.counts.uniqueItems,
                    membershipCount = it.counts.memberships,
                    isContinuationWindow = it.requestCursor != null,
                )
        }
        start(if (restoration?.groupKey == null) restoration?.requestCursor else null)
    }

    fun close() {
        generation++
        job?.cancel()
        owner = null
        query = null
        clearCursor()
        refreshed = false
        restoration = null
        mutableState.value = ListTagPagingState()
    }

    fun refresh() {
        val currentOwner = owner ?: return
        open(currentOwner, query ?: return, viewportCheckpoint)
    }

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

    private fun start(
        next: String?,
        direction: ListLoadDirection = ListLoadDirection.INITIAL,
    ) {
        val capturedOwner = owner ?: return
        val selected = query ?: return
        val token = generation
        if (next == null) cursors.clear()
        mutableState.value = state.value.copy(loading = true, error = null)
        val seek = tagRequestSeek(restoration, state.value, forwardSeek, direction, next)
        job = scope.launch { load(capturedOwner, selected, token, ListTagPageRequest(next, direction, seek)) }
    }

    private suspend fun load(
        owner: CollectionOwner,
        query: ListItemPageQuery,
        token: Long,
        request: ListTagPageRequest = ListTagPageRequest(),
    ) {
        if (!owns(owner, token)) return
        val result = reader.groups(owner, query, request.cursor, request.seek)
        if (!owns(owner, token)) return
        when (result) {
            is Outcome.Success -> apply(result.value, request)
            is Outcome.Failure -> recover(result.error, owner, query, token)
        }
    }

    private suspend fun owns(
        captured: CollectionOwner,
        token: Long,
    ): Boolean {
        val transportOwner = owners.collectionOwner.first()
        return token == generation && captured == owner && captured == transportOwner
    }

    private fun apply(
        result: ListTagGroupPage,
        request: ListTagPageRequest,
    ) {
        val page = result.page
        val direction = request.direction
        val restore = restoration
        val restoredKey = restore?.restoredKey(result)
        if (restore != null && restoredKey == null) {
            restoration = null
            fail(AppError.Conflict("Saved tag position changed. Refresh this list."), true)
            return
        }
        val previous = state.value
        if (!listVersionContinues(page.collectionVersion, revision, direction, page.nextCursor, cursors) ||
            !listPageAdvanced(previous.groups, page.items, page.nextCursor, direction, ListTagGroup::key)
        ) {
            fail(AppError.Conflict("Tag groups changed. Refresh this list."), true)
            return
        }
        val retained = retainListWindow(previous.groups, page.items, direction, viewportGroup, ListTagGroup::key)
        if (retained == null) {
            mutableState.value = previous.copy(loading = false)
            return
        }

        revision = page.collectionVersion
        cursor = if (direction == ListLoadDirection.EARLIER) null else page.nextCursor
        forwardSeek = if (direction == ListLoadDirection.EARLIER) ListTagGroupSeek() else request.seek
        cursor?.let(cursors::add)
        val navigation =
            listWindowNavigation(
                ListWindowNavigation(previous.hasMore, previous.hasEarlier),
                retained,
                direction,
                ListWindowPage(page.nextCursor, page.totalCount, request.anchored),
            )
        val loaded = loadedTagState(previous, result, retained, navigation)
        mutableState.value =
            if (direction == ListLoadDirection.INITIAL) {
                loaded.copy(restoredGroup = restoredKey, restoreGeneration = loaded.publication)
            } else {
                loaded
            }
        restoration = null
        val current = state.value
        val counts = ListTagViewportCounts(current.groupCount, current.uniqueItemCount, current.membershipCount)
        viewport.record(
            result,
            ListTagViewport(requireNotNull(owner), requireNotNull(query), page.collectionVersion, request.cursor, 0, counts),
        )
        viewport.retain(retained.rows.map(ListTagGroup::key).toSet())
        restoredKey?.let(viewport::remember)
    }

    private suspend fun recover(
        error: AppError,
        owner: CollectionOwner,
        query: ListItemPageQuery,
        token: Long,
    ) {
        val stale = error is AppError.Conflict && error.code == "paging_collection_changed"
        val expired = error is AppError.Validation && error.code == "paging_cursor_invalid"
        if ((stale || expired) && !refreshed) {
            refreshed = true
            clearCursor()
            mutableState.value = ListTagPagingState(loading = true)
            load(owner, query, token)
        } else {
            fail(error, stale || error is AppError.Validation)
        }
    }

    private fun clearCursor() {
        cursor = null
        revision = null
        cursors.clear()
        forwardSeek = ListTagGroupSeek()
        viewport.clear()
        restoration = null
    }

    private fun fail(
        error: AppError,
        refreshRequired: Boolean,
    ) {
        val denied =
            error is AppError.Access || error is AppError.Authentication || error is AppError.NotFound || error is AppError.FeatureDenied
        if (denied) clearCursor()
        val previous = if (denied) ListTagPagingState() else state.value
        mutableState.value = previous.copy(loading = false, error = error, refreshRequired = refreshRequired)
    }
}

private data class ListTagPageRequest(
    val cursor: String? = null,
    val direction: ListLoadDirection = ListLoadDirection.INITIAL,
    val seek: ListTagGroupSeek = ListTagGroupSeek(),
) {
    val anchored: Boolean
        get() = seek.anchor != null || cursor != null
}

private fun tagRequestSeek(
    restoration: ListTagViewport?,
    state: ListTagPagingState,
    forward: ListTagGroupSeek,
    direction: ListLoadDirection,
    cursor: String?,
): ListTagGroupSeek =
    when (direction) {
        ListLoadDirection.INITIAL -> ListTagGroupSeek(anchor = restoration?.groupKey as? ListTagGroupKey.Protected)
        ListLoadDirection.EARLIER -> ListTagGroupSeek(before = state.groups.firstOrNull()?.key as? ListTagGroupKey.Protected)
        ListLoadDirection.LATER ->
            if (cursor != null) {
                forward
            } else {
                ListTagGroupSeek(anchor = state.groups.lastOrNull()?.key as? ListTagGroupKey.Protected)
            }
    }

private fun loadedTagState(
    previous: ListTagPagingState,
    result: ListTagGroupPage,
    retained: ListResultWindow<ListTagGroup>,
    navigation: ListWindowNavigation,
): ListTagPagingState =
    previous.copy(
        groups = retained.rows,
        groupCount = result.page.totalCount ?: previous.groupCount,
        uniqueItemCount = result.uniqueItemCount ?: previous.uniqueItemCount,
        membershipCount = result.membershipCount ?: previous.membershipCount,
        loading = false,
        loaded = true,
        hasMore = navigation.hasMore,
        hasEarlier = navigation.hasEarlier,
        windowLimitReached = false,
        refreshRequired = false,
        error = null,
        publication = nextListPublication(),
    )
