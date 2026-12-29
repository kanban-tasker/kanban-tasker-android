package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.ui.BoardChoicePaging
import com.johnsontech.kanbantasker.core.ui.BoardChoiceState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class AgendaQuickTaskBoardChoices(
    repository: BoardCatalogRepository,
    private val scope: CoroutineScope,
    private val selected: (Int, Board) -> Unit,
    private val empty: (Int) -> Unit,
) {
    private val pages = BoardChoicePaging(repository, scope)
    private val mutableState = MutableStateFlow(AgendaQuickTaskState())
    val state = mutableState.asStateFlow()
    private var generation = 0L
    private var selection: Job? = null
    private var initialPage = false
    private var directWhenSingle = false

    init {
        scope.launch { pages.state.collect(::publishPage) }
    }

    fun open(
        workspaceId: Int,
        workspaceName: String,
        directWhenSingle: Boolean,
    ) {
        generation++
        selection?.cancel()
        initialPage = true
        this.directWhenSingle = directWhenSingle
        mutableState.value =
            AgendaQuickTaskState(
                picker = AgendaQuickTaskPicker.BOARD,
                workspaceId = workspaceId,
                workspaceName = workspaceName,
                boardChoices = BoardChoiceState(workspaceId = workspaceId),
            )
        pages.open(workspaceId)
    }

    fun close() {
        generation++
        selection?.cancel()
        pages.close()
        mutableState.value = AgendaQuickTaskState()
    }

    fun search(query: String) = pages.search(query)

    fun loadMore() = pages.loadMore()

    fun loadEarlier() = pages.loadEarlier()

    fun observe(viewport: com.johnsontech.kanbantasker.core.ui.BoardChoiceViewport) = pages.observe(viewport)

    fun retry() = pages.retry()

    fun select(boardId: Int) {
        val current = state.value
        val workspaceId = current.workspaceId ?: return
        if (current.loading) return
        val captured = generation
        mutableState.value = current.copy(loading = true, failure = null)
        selection =
            scope.launch {
                val page = requireNotNull(current.boardChoices)
                val result = pages.detail(boardId, page.readerGeneration, page.publication)
                if (captured != generation) return@launch
                when (result) {
                    is Outcome.Success -> {
                        close()
                        selected(workspaceId, result.value)
                    }
                    is Outcome.Failure -> mutableState.value = state.value.copy(loading = false, failure = result.error)
                }
            }
    }

    private fun publishPage(page: BoardChoiceState) {
        val current = state.value
        if (current.picker != AgendaQuickTaskPicker.BOARD) return
        if (page.workspaceId != current.workspaceId) {
            if (page.workspaceId == null) close()
            return
        }
        mutableState.value = current.copy(boardChoices = page)
        val completeInitialPage = page.loaded && page.error == null && page.query.isEmpty()
        if (!initialPage || !completeInitialPage) return
        initialPage = false
        resolveInitialPage(page)
    }

    private fun resolveInitialPage(page: BoardChoiceState) {
        val workspaceId = page.workspaceId ?: return
        if (page.hasMore) return
        when {
            page.totalCount == 0 && page.items.isEmpty() -> {
                close()
                empty(workspaceId)
            }
            directWhenSingle && page.totalCount == 1 && page.items.size == 1 -> select(page.items.single().id)
        }
    }
}
