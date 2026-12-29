package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A reversible 300-row discovery interval; selected metadata remains separately authorized. */
class BoardChoicePaging(
    private val repository: BoardCatalogRepository,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(BoardChoiceState())
    val state = mutableState.asStateFlow()
    private var owner: CollectionOwner? = null
    private var job: Job? = null
    private var readId = 0L
    private var cursor: String? = null
    private var cursorAnchor: Int? = null
    private var recentCursor: String? = null
    private var staleRefreshUsed = false
    private var refreshRetargetUsed = false
    private var scopeProofUsed = false
    private val reader =
        BoardChoicePageReader(repository, { state.value }, { owner }, { readId }) {
            if (scopeProofUsed) {
                false
            } else {
                scopeProofUsed = true
                true
            }
        }

    init {
        scope.launch {
            repository.collectionOwner.collect { next ->
                if (next != owner) {
                    owner = next
                    close()
                }
            }
        }
    }

    fun open(
        workspaceId: Int,
        expectedOwner: CollectionOwner? = null,
    ) {
        require(workspaceId > 0)
        if (expectedOwner != null && expectedOwner != owner) {
            close()
            fail(AppError.Authentication("The account changed. Reopen the board picker."), false)
            return
        }
        reset(workspaceId, "")
    }

    fun close() = reset(null, "")

    fun search(query: String) {
        if (query != state.value.query) reset(state.value.workspaceId, query)
    }

    fun retry() {
        if (!state.value.loading && state.value.query.length <= MAX_QUERY_LENGTH) {
            staleRefreshUsed = false
            refreshRetargetUsed = false
            scopeProofUsed = false
            start(BoardChoiceDirection.REFRESH)
        }
    }

    fun loadMore() {
        if (state.value.canRead() && state.value.hasMore) start(BoardChoiceDirection.LATER)
    }

    fun loadEarlier() {
        if (state.value.canRead() && state.value.hasEarlier) start(BoardChoiceDirection.EARLIER)
    }

    fun observe(viewport: BoardChoiceViewport) {
        val current = state.value
        if (current.owns(viewport) && current.items.any { it.id == viewport.id }) {
            mutableState.value = current.copy(viewport = viewport)
        }
    }

    suspend fun detail(
        boardId: Int,
        expectedGeneration: Long = state.value.readerGeneration,
        expectedPublication: Long = state.value.publication,
    ): Outcome<Board> {
        val result = reader.detail(boardId, expectedGeneration, expectedPublication) ?: return staleBoardChoiceSelection()
        if (result is Outcome.Failure) fail(result.error, false)
        return result
    }

    private fun reset(
        workspaceId: Int?,
        query: String,
    ) {
        job?.cancel()
        readId++
        cursor = null
        cursorAnchor = null
        recentCursor = null
        staleRefreshUsed = false
        refreshRetargetUsed = false
        scopeProofUsed = false
        mutableState.value = BoardChoiceState(workspaceId = workspaceId, query = query, readerGeneration = state.value.readerGeneration + 1)
        if (query.length > MAX_QUERY_LENGTH) {
            fail(AppError.Validation("Use at most $MAX_QUERY_LENGTH characters to search boards."), false)
        } else if (workspaceId != null && owner != null) {
            start(BoardChoiceDirection.FIRST)
        }
    }

    private fun start(direction: BoardChoiceDirection) {
        val current = state.value
        val workspace = current.workspaceId ?: return
        val capturedOwner = owner ?: return
        job?.cancel()
        if (direction != BoardChoiceDirection.REFRESH) scopeProofUsed = false
        if (direction == BoardChoiceDirection.REFRESH || direction == BoardChoiceDirection.EARLIER) recentCursor = null
        val seek = boardChoiceSeek(current, direction, cursor, cursorAnchor)
        val request = BoardChoiceRead(workspace, capturedOwner, current.readerGeneration, ++readId, current.query, direction, seek)
        mutableState.value = current.copy(loading = true, error = null)
        job =
            scope.launch {
                val result = reader.read(request) ?: return@launch
                when (result) {
                    is Outcome.Success -> accept(result.value.page, request, result.value.hasEarlier)
                    is Outcome.Failure -> recover(result.error, request)
                }
            }
    }

    private fun accept(
        result: BoardCatalogPage,
        request: BoardChoiceRead,
        earlier: Boolean?,
    ) {
        val current = state.value
        val invalid = boardChoicePageError(current, result, request, recentCursor)
        if (invalid != null) {
            recover(invalid, request)
            return
        }
        val next = retainBoardChoices(current, result, request, earlier)
        if (next == null) {
            // A newer gesture owns admission. Keep the reachable interval and remint
            // from its real edge when the user approaches that edge again.
            mutableState.value = current.copy(loading = false, error = null)
            if (request.direction == BoardChoiceDirection.REFRESH && staleRefreshUsed) {
                if (!refreshRetargetUsed) {
                    refreshRetargetUsed = true
                    start(BoardChoiceDirection.REFRESH)
                } else {
                    fail(AppError.Conflict("Boards changed. Refresh the visible choices."), true)
                }
            }
            return
        }
        recentCursor = request.seek.cursor
        cursor = result.page.nextCursor.takeUnless { request.direction == BoardChoiceDirection.EARLIER }
        cursorAnchor = request.seek.anchor
        mutableState.value = next
    }

    private fun recover(
        error: AppError,
        request: BoardChoiceRead,
    ) {
        val recovery = boardChoiceRecovery(error, state.value, request, staleRefreshUsed, refreshRetargetUsed)
        if (recovery != BoardChoiceRecoveryPolicy.FAIL) {
            cursor = null
            cursorAnchor = null
            recentCursor = null
            mutableState.value = state.value.withoutBoardChoiceMetadata()
        }
        when (recovery) {
            BoardChoiceRecoveryPolicy.REBASE -> {
                staleRefreshUsed = true
                refreshRetargetUsed = false
                start(BoardChoiceDirection.REFRESH)
            }
            BoardChoiceRecoveryPolicy.RETARGET -> {
                staleRefreshUsed = true
                refreshRetargetUsed = true
                start(BoardChoiceDirection.REFRESH)
            }
            BoardChoiceRecoveryPolicy.MANUAL -> fail(error, true)
            BoardChoiceRecoveryPolicy.FAIL -> fail(error, error is AppError.Conflict && error.code == "paging_collection_changed")
        }
    }

    private fun fail(
        error: AppError,
        refreshRequired: Boolean,
    ) {
        val denied =
            error is AppError.Access || error is AppError.Authentication || error is AppError.NotFound || error is AppError.FeatureDenied
        val old = state.value
        val current =
            if (denied) {
                BoardChoiceState(
                    workspaceId = old.workspaceId,
                    query = old.query,
                    readerGeneration =
                        old.readerGeneration + 1,
                )
            } else {
                old
            }
        if (denied) {
            cursor = null
            recentCursor = null
        }
        mutableState.value = current.copy(loading = false, error = error, refreshRequired = refreshRequired)
    }
}

private const val MAX_QUERY_LENGTH = 500
