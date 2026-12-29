package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TagCatalogPage
import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import com.johnsontech.kanbantasker.core.model.TaskTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A tag manager owns one reversible window, not a Room catalog or cursor history. */
internal class TagCatalogWindow(
    private val reader: TagCatalogRepository,
    private val scope: CoroutineScope,
    private val authorityChanged: () -> Unit,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutableState = MutableStateFlow(TagCatalogWindowState())
    val state = mutableState.asStateFlow()
    var owner: CollectionOwner? = null
        private set
    private var workspaceId: Int? = null
    private var generation = 0L
    private var job: Job? = null
    private var cursor: String? = null
    private var viewportId: Int? = null
    private var forwardAnchor: Int? = null

    init {
        scope.launch {
            reader.collectionOwner.collect { next ->
                if (next != owner) {
                    owner = next
                    authorityChanged()
                    reset(state.value.query)
                    if (next != null && workspaceId != null) load(false, replace = true)
                }
            }
        }
    }

    fun open(workspace: Int) {
        require(workspace > 0)
        if (workspaceId == workspace) {
            refresh()
            return
        }
        workspaceId = workspace
        reset("")
        load(false, replace = true)
    }

    fun search(query: String) {
        if (query == state.value.query) return
        reset(query.take(500))
        load(false, replace = true)
    }

    fun rememberViewport(tagId: Int) {
        if (state.value.items.any { it.id == tagId }) viewportId = tagId
    }

    fun more(preceding: Boolean) {
        val current = state.value
        val available = if (preceding) current.hasEarlier else current.hasMore
        if (available && current.error == null) load(preceding)
    }

    fun refresh() {
        if (nowMillis() < state.value.retryNotBeforeMillis) return
        generation++
        job?.cancel()
        cursor = null
        mutableState.value = state.value.copy(loading = false, generation = generation)
        load(false, replace = true, anchor = viewportId)
    }

    fun invalidate() {
        generation++
        job?.cancel()
        mutableState.value = state.value.copy(loading = false, generation = generation)
    }

    private fun reset(query: String) {
        invalidate()
        cursor = null
        viewportId = null
        forwardAnchor = null
        mutableState.value = TagCatalogWindowState(query = query, generation = generation)
    }

    private fun load(
        preceding: Boolean,
        replace: Boolean = false,
        anchor: Int? = null,
    ) {
        val currentOwner = owner ?: return
        val workspace = workspaceId ?: return
        val current = state.value
        if (current.loading || nowMillis() < current.retryNotBeforeMillis) return
        val request = request(current, preceding, replace, anchor)
        val token = generation
        mutableState.value = current.copy(loading = true, error = null)
        job =
            scope.launch {
                val result = reader.page(workspace, request, currentOwner)
                if (!ownsRequest(token, currentOwner, workspace)) return@launch
                when (result) {
                    is Outcome.Success -> apply(result.value, preceding, replace)
                    is Outcome.Failure -> recover(result.error, replace, request.anchorTagId != null)
                }
            }
    }

    private fun ownsRequest(
        token: Long,
        expectedOwner: CollectionOwner,
        workspace: Int,
    ) = token == generation && expectedOwner == owner && workspace == workspaceId

    private fun request(
        current: TagCatalogWindowState,
        preceding: Boolean,
        replace: Boolean,
        anchor: Int?,
    ): TagCatalogQuery {
        val before = if (preceding) current.items.firstOrNull()?.id else null
        return TagCatalogQuery(
            query = current.query,
            cursor = if (!preceding && !replace) cursor else null,
            anchorTagId =
                if (replace) {
                    anchor
                } else if (!preceding && cursor == null) {
                    forwardAnchor
                } else {
                    null
                },
            beforeTagId = before,
            collectionVersion = if (replace) null else current.collectionVersion,
        )
    }

    private fun apply(
        result: TagCatalogPage,
        preceding: Boolean,
        replace: Boolean,
    ) {
        val current = state.value
        val page = result.page
        if (!replace && page.collectionVersion != current.collectionVersion) {
            recover(AppError.Conflict("Tags changed. Refresh to continue."), replace)
            return
        }
        val combined = combineTags(current.items, page.items, preceding, replace)
        val retained = TagCatalogWindowPlan.retain(combined, viewportId, preceding)
        if (retained == null) {
            mutableState.value = current.copy(loading = false)
            return
        }
        val droppedHead = retained.firstOrNull()?.id != combined.firstOrNull()?.id
        val droppedTail = retained.lastOrNull()?.id != combined.lastOrNull()?.id
        cursor = nextTagCursor(cursor, page.nextCursor, preceding, droppedTail)
        if (droppedTail || cursor == null) forwardAnchor = retained.lastOrNull()?.id
        mutableState.value =
            current.copy(
                items = retained,
                totalCount = page.totalCount ?: current.totalCount,
                collectionVersion = page.collectionVersion,
                loaded = true,
                loading = false,
                hasEarlier = earlierTags(current.hasEarlier, result, preceding, replace, droppedHead),
                hasMore = laterTags(current.hasMore, page.nextCursor, preceding, droppedTail),
                error = null,
                retryNotBeforeMillis = 0,
            )
    }

    private fun recover(
        error: AppError,
        replace: Boolean,
        anchored: Boolean = false,
    ) {
        when {
            error is AppError.NotFound && anchored -> {
                // An absent anchor does not prove workspace access was lost.
                mutableState.value = state.value.copy(loading = false)
                load(false, replace = true)
            }
            error is AppError.Conflict && !replace -> refresh()
            else -> fail(error)
        }
    }

    private fun fail(error: AppError) {
        val denied =
            error is AppError.Authentication || error is AppError.Access || error is AppError.FeatureDenied || error is AppError.NotFound
        val current = state.value
        val cooldown = (error as? AppError.RateLimited)?.retryAfterMillis?.coerceAtLeast(1000) ?: 0
        mutableState.value =
            current.copy(
                items = if (denied) emptyList() else current.items,
                loading = false,
                error = error,
                retryNotBeforeMillis = nowMillis() + cooldown,
            )
    }
}

private fun combineTags(
    current: List<TaskTag>,
    page: List<TaskTag>,
    preceding: Boolean,
    replace: Boolean,
) = when {
    replace -> page
    preceding -> (page + current).distinctBy { it.id }
    else -> (current + page).distinctBy { it.id }
}

private fun nextTagCursor(
    current: String?,
    next: String?,
    preceding: Boolean,
    droppedTail: Boolean,
) = when {
    droppedTail -> null
    preceding -> current
    else -> next
}

private fun earlierTags(
    current: Boolean,
    result: TagCatalogPage,
    preceding: Boolean,
    replace: Boolean,
    droppedHead: Boolean,
) = if (preceding) result.page.nextCursor != null else droppedHead || if (replace) result.isAnchoredWindow else current

private fun laterTags(
    current: Boolean,
    cursor: String?,
    preceding: Boolean,
    droppedTail: Boolean,
) = droppedTail || if (preceding) current else cursor != null
