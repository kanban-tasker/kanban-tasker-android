package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.WorkspaceArchiveFilter
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One bounded owner for workspace selectors and the workspace catalog. */
class WorkspaceChoicePaging(
    private val repository: WorkspaceCatalogRepository,
    private val scope: CoroutineScope,
    private val archive: WorkspaceArchiveFilter = WorkspaceArchiveFilter.ACTIVE,
    private val ownerChanged: (CollectionOwner?) -> Unit = {},
) {
    private val mutableState = MutableStateFlow(WorkspaceChoiceState())
    val state = mutableState.asStateFlow()
    private var owner: CollectionOwner? = null
    private var observedOwner = false
    private var visible = false
    private var job: Job? = null
    private var readId = 0L
    private var cursorAnchor: Int? = null
    private var recentCursor: String? = null
    private var staleRefreshUsed = false
    private val readAcceptance = ReadAcceptance()

    init {
        scope.launch {
            repository.collectionOwner.collect { next ->
                if (!observedOwner || next != owner) {
                    observedOwner = true
                    owner = next
                    ownerChanged(next)
                    reset("")
                }
            }
        }
    }

    fun open() {
        visible = true
        reset("")
    }

    fun close() {
        visible = false
        reset("")
    }

    fun search(query: String) {
        if (query != state.value.query) reset(query)
    }

    fun startOfList() = reset(state.value.query)

    fun refresh() {
        if (!state.value.loading && state.value.query.length <= MAX_QUERY_LENGTH) {
            staleRefreshUsed = false
            start(WorkspaceChoiceDirection.REFRESH)
        }
    }

    fun retry() = refresh()

    fun actions() = WorkspaceChoiceActions(::search, ::loadMore, ::retry, ::loadEarlier, ::startOfList, ::observe)

    fun loadMore() {
        if (canRead() && state.value.hasMore) start(WorkspaceChoiceDirection.LATER)
    }

    fun loadEarlier() {
        if (canRead() && state.value.hasEarlier) start(WorkspaceChoiceDirection.EARLIER)
    }

    fun observe(viewport: WorkspaceChoiceViewport) {
        val current = state.value
        val matches = viewport.readerGeneration == current.readerGeneration && viewport.publication == current.publication
        if (matches && current.items.any { it.id == viewport.workspaceId }) {
            mutableState.value = current.copy(viewport = viewport)
        }
    }

    private fun canRead() = !state.value.loading && !state.value.refreshRequired && state.value.error == null

    private fun reset(query: String) {
        job?.cancel()
        readId++
        cursorAnchor = null
        recentCursor = null
        staleRefreshUsed = false
        mutableState.value = WorkspaceChoiceState(query = query, readerGeneration = state.value.readerGeneration + 1)
        if (query.length > MAX_QUERY_LENGTH) {
            readAcceptance.fail(AppError.Validation("Use at most $MAX_QUERY_LENGTH characters to search workspaces."), false)
        } else if (visible && owner != null) {
            start(WorkspaceChoiceDirection.FIRST)
        }
    }

    private fun start(direction: WorkspaceChoiceDirection) {
        val capturedOwner = owner ?: return
        if (!visible) return
        val current = state.value
        val seek = workspaceChoiceSeek(current, direction, cursorAnchor)
        val request = WorkspaceChoiceRead(current.readerGeneration, ++readId, capturedOwner, current.query, direction, seek)
        job?.cancel()
        if (direction != WorkspaceChoiceDirection.LATER) recentCursor = null
        mutableState.value = current.copy(loading = true, error = null)
        job = scope.launch { readAcceptance.load(request) }
    }

    private inner class ReadAcceptance {
        suspend fun load(request: WorkspaceChoiceRead) {
            val result =
                repository.page(
                    WorkspaceCatalogQuery(request.query, archive, request.seek.cursor, request.seek.anchor, request.seek.before),
                    request.owner,
                )
            if (!owns(request)) return
            when (result) {
                is Outcome.Success -> accept(result.value, request)
                is Outcome.Failure -> recover(result.error)
            }
        }

        private suspend fun accept(
            result: WorkspaceCatalogPage,
            request: WorkspaceChoiceRead,
        ) {
            val error = workspaceChoicePageError(state.value, result, request.direction, request.seek, recentCursor)
            if (error != null || (archive == WorkspaceArchiveFilter.ACTIVE && result.page.items.any { it.archivedAt != null })) {
                fail(error ?: changedWorkspaceWindow(), true)
                return
            }
            val earlier = earlierProof(result, request) ?: return
            if (!owns(request)) return
            val retained = retainWorkspaceChoices(state.value, result, request.direction, request.seek, earlier)
            if (retained == null) {
                fail(AppError.Conflict("The visible workspace moved. Refresh from its current position."), true)
                return
            }
            cursorAnchor = request.seek.anchor
            recentCursor = result.page.nextCursor
            mutableState.value = retained
        }

        private suspend fun earlierProof(
            result: WorkspaceCatalogPage,
            request: WorkspaceChoiceRead,
        ): Boolean? =
            when {
                request.direction == WorkspaceChoiceDirection.EARLIER -> result.page.nextCursor != null
                request.direction != WorkspaceChoiceDirection.REFRESH || request.seek.anchor == null -> false
                else -> readEarlierProof(result, request)
            }

        private suspend fun readEarlierProof(
            result: WorkspaceCatalogPage,
            request: WorkspaceChoiceRead,
        ): Boolean? {
            val proof =
                repository.page(
                    WorkspaceCatalogQuery(request.query, archive, beforeWorkspaceId = request.seek.anchor),
                    request.owner,
                )
            if (!owns(request)) return null
            if (proof is Outcome.Failure) {
                fail(proof.error, true)
                return null
            }
            val page = (proof as Outcome.Success).value
            val seek = WorkspaceChoiceSeek(before = request.seek.anchor)
            val error =
                workspaceChoicePageError(
                    state.value.copy(collectionVersion = result.page.collectionVersion),
                    page,
                    WorkspaceChoiceDirection.EARLIER,
                    seek,
                    null,
                )
            val matchingCounts =
                page.page.totalCount == result.page.totalCount &&
                    page.activeCount == result.activeCount &&
                    page.archivedCount == result.archivedCount
            if (error != null || !matchingCounts) {
                fail(error ?: changedWorkspaceWindow(), true)
                return null
            }
            return page.page.items.isNotEmpty()
        }

        private fun recover(error: AppError) {
            val stale = error is AppError.Conflict && error.code == "paging_collection_changed"
            if (stale && !staleRefreshUsed) {
                staleRefreshUsed = true
                recentCursor = null
                mutableState.value =
                    state.value.copy(
                        collectionVersion = null,
                        totalCount = null,
                        activeCount = null,
                        archivedCount = null,
                        nextCursor = null,
                        hasMore = false,
                        hasEarlier = false,
                    )
                start(WorkspaceChoiceDirection.REFRESH)
            } else {
                fail(error, stale || error is AppError.Validation)
            }
        }

        private fun owns(request: WorkspaceChoiceRead) =
            visible && owner == request.owner && state.value.readerGeneration == request.generation && readId == request.readId

        fun fail(
            error: AppError,
            refreshRequired: Boolean,
        ) {
            val denied =
                error is AppError.Access ||
                    error is AppError.Authentication ||
                    error is AppError.NotFound ||
                    error is AppError.FeatureDenied
            val current =
                if (denied) {
                    WorkspaceChoiceState(
                        query = state.value.query,
                        readerGeneration = state.value.readerGeneration,
                    )
                } else {
                    state.value
                }
            mutableState.value =
                current.copy(
                    loading = false,
                    error = error,
                    refreshRequired = refreshRequired,
                    anchorMissing = error is AppError.NotFound && state.value.viewport != null,
                    collectionVersion = null,
                    totalCount = null,
                    activeCount = null,
                    archivedCount = null,
                    nextCursor = null,
                    hasMore = false,
                    hasEarlier = false,
                )
        }
    }
}

private data class WorkspaceChoiceRead(
    val generation: Long,
    val readId: Long,
    val owner: CollectionOwner,
    val query: String,
    val direction: WorkspaceChoiceDirection,
    val seek: WorkspaceChoiceSeek,
)

private const val MAX_QUERY_LENGTH = 500
