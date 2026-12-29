package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** An on-demand destination window, never a substitute for the selected column's current authorization. */
class ColumnChoicePaging(
    private val repository: ColumnCatalogRepository,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(ColumnChoiceState())
    val state = mutableState.asStateFlow()
    private var owner: CollectionOwner? = null
    private var workspaceId: Int? = null
    private var boardId: Int? = null
    private var generation = 0L
    private var job: Job? = null
    private var cursor: String? = null
    private var version: String? = null
    private var staleRefreshUsed = false
    private val cursors = mutableSetOf<String>()

    init {
        scope.launch {
            repository.collectionOwner.collect { next ->
                if (next != owner) {
                    if (owner != null || next == null) {
                        workspaceId = null
                        boardId = null
                    }
                    owner = next
                    reset("")
                }
            }
        }
    }

    fun open(
        workspaceId: Int,
        boardId: Int,
        expectedOwner: CollectionOwner? = null,
    ) {
        require(workspaceId > 0 && boardId > 0)
        if (expectedOwner != null && expectedOwner != owner) {
            close()
            mutableState.value = state.value.copy(error = AppError.Authentication("The account changed. Reopen the column picker."))
            return
        }
        this.workspaceId = workspaceId
        this.boardId = boardId
        reset("")
    }

    fun close() {
        workspaceId = null
        boardId = null
        reset("")
    }

    fun search(query: String) {
        if (query != state.value.query) reset(query)
    }

    fun retry() {
        if (!state.value.loading) reset(state.value.query)
    }

    fun loadMore() {
        if (!state.value.loading && !state.value.refreshRequired && state.value.error == null) cursor?.let(::start)
    }

    suspend fun detail(columnId: Int): Outcome<KanbanColumn> {
        val destination = currentDestination ?: return staleSelection()
        val captured = generation
        val capturedOwner = owner
        if (capturedOwner == null || state.value.items.none { it.id == columnId }) return staleSelection()
        val result = repository.detail(destination.first, destination.second, columnId, expectedOwner = capturedOwner)
        if (captured != generation) return staleSelection()
        return validateDetail(result, destination.second, columnId)
    }

    private val currentDestination: Pair<Int, Int>?
        get() = workspaceId?.let { workspace -> boardId?.let { workspace to it } }

    private fun validateDetail(
        result: Outcome<KanbanColumn>,
        board: Int,
        columnId: Int,
    ): Outcome<KanbanColumn> =
        when (result) {
            is Outcome.Success ->
                if (result.value.id == columnId &&
                    result.value.boardId == board &&
                    !result.value.isArchive
                ) {
                    result
                } else {
                    staleSelection()
                }
            is Outcome.Failure -> {
                fail(result.error, false)
                result
            }
        }

    private fun reset(query: String) {
        generation++
        job?.cancel()
        cursor = null
        version = null
        cursors.clear()
        staleRefreshUsed = false
        mutableState.value = ColumnChoiceState(workspaceId = workspaceId, boardId = boardId, query = query, readerGeneration = generation)
        if (query.length > MAX_QUERY_LENGTH) {
            mutableState.value =
                state.value.copy(error = AppError.Validation("Use at most $MAX_QUERY_LENGTH characters to search columns."))
            return
        }
        if (workspaceId != null && owner != null) start(null)
    }

    private fun start(next: String?) {
        val captured = generation
        mutableState.value = state.value.copy(loading = true, error = null)
        job = scope.launch { load(next, captured) }
    }

    private suspend fun load(
        next: String?,
        captured: Long,
    ) {
        if (captured != generation) return
        val destination = currentDestination ?: return
        val capturedOwner = owner ?: return
        val result = repository.page(destination.first, destination.second, state.value.query, next, expectedOwner = capturedOwner)
        if (captured != generation) return
        when (result) {
            is Outcome.Success -> apply(result.value, next)
            is Outcome.Failure -> recover(result.error, captured)
        }
    }

    private fun apply(
        page: CollectionPage<KanbanColumn>,
        requested: String?,
    ) {
        if ((requested != null && version != page.collectionVersion) || page.nextCursor?.let { it in cursors } == true) {
            fail(AppError.Conflict("Columns changed. Refresh the choices."), true)
            return
        }
        page.nextCursor?.let(cursors::add)
        cursor = page.nextCursor
        version = page.collectionVersion
        val current = state.value
        mutableState.value =
            current.copy(
                items = (if (requested == null) page.items else current.items + page.items).distinctBy(KanbanColumn::id),
                totalCount = if (requested == null) page.totalCount else current.totalCount,
                loaded = true,
                loading = false,
                hasMore = cursor != null,
                error = null,
                refreshRequired = false,
            )
    }

    private suspend fun recover(
        error: AppError,
        captured: Long,
    ) {
        val stale = error is AppError.Conflict && error.code == "paging_collection_changed"
        if (stale && !staleRefreshUsed) {
            staleRefreshUsed = true
            version = null
            cursor = null
            cursors.clear()
            mutableState.value = ColumnChoiceState(workspaceId, boardId, state.value.query, loading = true, readerGeneration = generation)
            load(null, captured)
        } else {
            fail(error, stale)
        }
    }

    private fun fail(
        error: AppError,
        refreshRequired: Boolean,
    ) {
        val denied =
            error is AppError.Access || error is AppError.Authentication || error is AppError.NotFound || error is AppError.FeatureDenied
        val current = if (denied) ColumnChoiceState(workspaceId, boardId, state.value.query) else state.value
        if (denied) cursor = null
        mutableState.value = current.copy(loading = false, error = error, refreshRequired = refreshRequired)
    }
}

private fun staleSelection() = Outcome.Failure(AppError.Conflict("Column selection changed. Choose the column again."))

private const val MAX_QUERY_LENGTH = 500
