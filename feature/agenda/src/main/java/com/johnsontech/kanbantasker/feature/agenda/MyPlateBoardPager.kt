package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MyPlateBoardPage(
    val query: String = "",
    val items: List<MyPlateBoardOption> = emptyList(),
    val nextCursor: String? = null,
    val totalCount: Int? = null,
    val version: String? = null,
    val loading: Boolean = false,
    val error: AppError? = null,
    val selected: MyPlateBoardOption? = null,
    val draftSelected: MyPlateBoardOption? = null,
    val invalidated: Boolean = false,
    val readerGeneration: Long = 0,
    val position: MyPlateWindowPosition<Int> = MyPlateWindowPosition(),
) {
    val options: List<MyPlateBoardOption> get() = (listOfNotNull(selected, draftSelected) + items).distinctBy { it.identity }
}

/** Independent choice window; applied/draft scalars never depend on its retained slice. */
internal class MyPlateBoardPager(
    private val repository: GroupedAgendaRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<MyPlateUiState>,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val generation = GenerationGuard()
    private val reader = MyPlateBoardWindowReader(repository)
    private var job: Job? = null
    private var refreshedStale = false
    private var retryAt = 0L

    fun search(
        query: String,
        debounce: Boolean = false,
    ) {
        generation.advance()
        job?.cancel()
        job = null
        val previous = state.value.boardPage
        val cooldownError = previous.error.takeIf { nowMillis() < retryAt }
        state.update {
            it.copy(
                boardPage =
                    MyPlateBoardPage(
                        query = query,
                        selected = previous.selected,
                        draftSelected = previous.draftSelected,
                        error = cooldownError,
                    ),
            )
        }
        refreshedStale = false
        read(debounce = debounce)
    }

    fun more(preceding: Boolean = false) {
        val page = state.value.boardPage
        val available = if (preceding) page.position.hasEarlier else page.position.hasMore
        if (!available || page.invalidated || page.error != null) return
        read(preceding = preceding, continuation = true)
    }

    fun retry() {
        refreshedStale = false
        read()
    }

    fun clear() {
        generation.advance()
        job?.cancel()
        job = null
        retryAt = 0
        state.update { it.copy(boardPage = MyPlateBoardPage()) }
    }

    fun viewport(
        ids: List<Int>,
        offset: Int,
        token: Long,
    ) {
        state.update { current ->
            val page = current.boardPage
            if (page.readerGeneration != token || ids.any { id -> page.items.none { it.identity.boardId == id } }) return@update current
            current.copy(
                boardPage = page.copy(position = page.position.copy(first = ids.firstOrNull(), visible = ids.toSet(), offset = offset)),
            )
        }
    }

    private fun read(
        debounce: Boolean = false,
        preceding: Boolean = false,
        continuation: Boolean = false,
    ) {
        if (job?.isActive == true || nowMillis() < retryAt) return
        val before = state.value
        val query = before.boardWindowQuery() ?: return
        val owner = before.myPlateOwner ?: return
        val authority = before.authorityGeneration
        val page = before.boardPage
        val token = generation.advance()
        state.update { it.copy(boardPage = page.copy(loading = true, error = null, readerGeneration = token)) }
        job =
            scope.launch {
                try {
                    if (debounce) delay(300)
                    val result = reader.read(query, page, owner, preceding, continuation)
                    if (!owns(token, owner, query, authority)) return@launch
                    publish(result, preceding, continuation)
                } finally {
                    if (generation.owns(token)) job = null
                }
            }
    }

    private fun publish(
        result: Outcome<MyPlateBoardRead>,
        preceding: Boolean,
        continuation: Boolean,
    ) {
        when (result) {
            is Outcome.Failure -> failed(result.error)
            is Outcome.Success -> accept(result.value, preceding, continuation)
        }
    }

    private fun accept(
        read: MyPlateBoardRead,
        preceding: Boolean,
        continuation: Boolean,
    ) {
        val page = read.page
        val previous = state.value.boardPage
        val incoming = page.items.map { MyPlateBoardOption(MyPlateBoardIdentity(it.workspaceId, it.id), it.name, it.workspaceName) }
        val merged =
            (
                if (!continuation) {
                    incoming
                } else if (preceding) {
                    incoming + previous.items
                } else {
                    previous.items + incoming
                }
            ).distinctBy { it.identity }
        val positionBefore =
            previous.position.copy(
                visible = previous.position.visible - setOfNotNull(read.missingAnchor),
                first =
                    previous.position.first.takeUnless {
                        it ==
                            read.missingAnchor
                    },
            )
        val retained = retainMyPlateRows(merged, positionBefore.visible, preceding, MY_PLATE_TASK_LIMIT) { it.identity.boardId }
        val progressed = retained?.let { retainsIncomingMyPlateRows(previous.items, incoming, it) { row -> row.identity.boardId } } != false
        if (retained == null || !progressed) {
            failed(AppError.Network("The visible board choices changed. Refresh to retry."))
            return
        }
        val position =
            positionBefore.accepted(
                merged.map { it.identity.boardId },
                retained.map { it.identity.boardId },
                page.nextCursor != null,
                preceding,
            )
        state.update {
            it.copy(
                boardPage =
                    previous.copy(
                        items = retained,
                        position = position,
                        selected = previous.selected.resolved(read),
                        draftSelected = previous.draftSelected.resolved(read),
                        nextCursor = page.nextCursor,
                        totalCount =
                            page.totalCount ?: previous.totalCount,
                        version = page.collectionVersion,
                        loading = false,
                        error = null,
                        invalidated = false,
                    ),
            )
        }
    }

    private fun failed(error: AppError) {
        if (error is AppError.RateLimited) retryAt = nowMillis() + error.retryAfterMillis
        if (error is AppError.Conflict && error.code == "paging_collection_changed" && !refreshedStale) {
            refreshedStale = true
            job = null
            read()
            return
        }
        val denied = error.removesAgendaAccess()
        state.update {
            if (denied) {
                it.retiredAuthority(error)
            } else {
                it.copy(boardPage = it.boardPage.copy(loading = false, error = error, invalidated = error.requiresAgendaRefresh()))
            }
        }
    }

    private fun owns(
        token: Long,
        owner: CollectionOwner,
        query: AgendaQuery,
        authority: Long,
    ): Boolean =
        generation.owns(token) &&
            state.value.authorityGeneration == authority &&
            state.value.myPlateOwner == owner &&
            state.value.selectedWorkspaceId == query.workspaceId &&
            state.value.allWorkspaces == (query.scope == AgendaScope.ALL) &&
            state.value.boardPage.query == query.query
}

private fun MyPlateBoardOption?.resolved(read: MyPlateBoardRead): MyPlateBoardOption? =
    if (this != null && read.choices.containsKey(identity.boardId)) read.choices[identity.boardId] else this

private fun MyPlateUiState.boardWindowQuery(): AgendaQuery? {
    if (pagedContent == null || selectedWorkspaceId == null) return null
    return AgendaQuery(
        scope = if (allWorkspaces) AgendaScope.ALL else AgendaScope.CURRENT,
        workspaceId = selectedWorkspaceId,
        query = boardPage.query,
    )
}
