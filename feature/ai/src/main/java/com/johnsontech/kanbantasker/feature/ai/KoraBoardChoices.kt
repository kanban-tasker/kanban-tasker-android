package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.ui.BoardChoicePaging
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class KoraBoardChoices(
    private val repository: BoardCatalogRepository,
    private val scope: CoroutineScope,
    private val selected: (Int, Board?) -> Unit,
) {
    private val pages = BoardChoicePaging(repository, scope)
    private val mutableState = MutableStateFlow(KoraBoardChoiceState())
    val state = mutableState.asStateFlow()
    private var generation = 0L
    private var selection: Job? = null

    init {
        scope.launch {
            pages.state.collect { page ->
                val current = state.value
                if (current.visible && page.workspaceId == null) {
                    close()
                } else {
                    mutableState.value = current.copy(page = page)
                }
            }
        }
    }

    fun open(workspaceId: Int) {
        close()
        pages.open(workspaceId)
        mutableState.value = KoraBoardChoiceState(visible = true, page = pages.state.value)
    }

    fun close() {
        generation++
        selection?.cancel()
        pages.close()
        mutableState.value = KoraBoardChoiceState()
    }

    fun search(query: String) = pages.search(query)

    fun more() = pages.loadMore()

    fun earlier() = pages.loadEarlier()

    fun observe(viewport: com.johnsontech.kanbantasker.core.ui.BoardChoiceViewport) = pages.observe(viewport)

    fun retry() = pages.retry()

    fun select(boardId: Int?) {
        val current = state.value
        val workspaceId = current.page.workspaceId ?: return
        if (!current.visible || current.selecting) return
        if (boardId == null) {
            close()
            selected(workspaceId, null)
            return
        }
        val captured = generation
        mutableState.value = current.copy(selecting = true, error = null)
        selection =
            scope.launch {
                val result = pages.detail(boardId, current.page.readerGeneration, current.page.publication)
                if (captured != generation) return@launch
                when (result) {
                    is Outcome.Success -> {
                        close()
                        selected(workspaceId, result.value)
                    }
                    is Outcome.Failure -> mutableState.value = state.value.copy(selecting = false, error = result.error)
                }
            }
    }

    /** Only the selected context needs a detail read; All boards never enumerates the catalog. */
    suspend fun refreshSelected(
        workspaceId: Int,
        boardId: Int?,
        locked: Boolean,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<List<Board>> {
        if (boardId == null) return Outcome.Success(emptyList())
        return when (val result = repository.metadata(workspaceId, boardId, expectedOwner)) {
            is Outcome.Success -> validateSelected(result.value, workspaceId, boardId, locked)
            is Outcome.Failure -> if (!locked && result.error is AppError.NotFound) Outcome.Success(emptyList()) else result
        }
    }

    private fun validateSelected(
        board: Board,
        workspaceId: Int,
        boardId: Int,
        locked: Boolean,
    ): Outcome<List<Board>> =
        when {
            board.id != boardId || board.workspaceId != workspaceId ->
                Outcome.Failure(AppError.Access("Board context did not match this workspace."))
            !locked && board.archivedAt != null -> Outcome.Success(emptyList())
            else -> Outcome.Success(listOf(board))
        }
}
