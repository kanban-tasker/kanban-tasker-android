package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.model.AgendaGrouping
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** One active read, one latest pending refresh, and no visited-page history. */
internal class MyPlateGroupedLoader(
    private val repository: GroupedAgendaRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<MyPlateUiState>,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val generation = GenerationGuard()
    private val reader = MyPlateWindowReader(repository)
    private var job: Job? = null
    private var owner: CollectionOwner? = state.value.myPlateOwner
    private var staleRefreshUsed = false
    private var pendingRefresh = false
    private var retryAt = 0L

    init {
        scope.launch {
            repository.collectionOwner.collect { next ->
                if (next != owner) {
                    owner = next
                    clear()
                    if (next != null) load()
                }
            }
        }
    }

    fun load(
        debounce: Boolean = false,
        automatic: Boolean = false,
    ) {
        val expected = owner ?: return clear()
        if (state.value.selectedWorkspaceId == null) return clear()
        val query = state.value.groupedQuery()
        val previous = state.value.pagedContent?.takeIf { it.sameQuery(query) }
        if (deferRefresh(previous)) return
        if (nowMillis() < retryAt) return
        if (!automatic) staleRefreshUsed = false
        val token = generation.advance()
        val authority = state.value.authorityGeneration
        job?.cancel()
        pendingRefresh = false
        state.update {
            it.copy(
                queryChanging = previous == null && it.hasContent,
                loading = !it.hasContent,
                refreshing = it.hasContent,
                error = null,
                readerGeneration = token,
                myPlateOwner = expected,
            )
        }
        job =
            scope.launch {
                try {
                    if (debounce) delay(300)
                    val result = reader.read(query, previous, expected)
                    if (owns(token, expected, query, authority)) accept(result)
                } finally {
                    finish(token, authority)
                }
            }
    }

    fun loadMoreGroups(preceding: Boolean = false) = boundary(null, preceding)

    fun loadMoreTasks(
        identity: MyPlateGroupIdentity,
        preceding: Boolean = false,
    ) = boundary(identity.value, preceding)

    private fun boundary(
        key: String?,
        preceding: Boolean,
    ) {
        val content = state.value.pagedContent ?: return
        if (!myPlateReadReady(state.value, content, key, preceding) || job?.isActive == true || nowMillis() < retryAt) return
        val expected = owner ?: return
        val token = generation.current()
        val authority = state.value.authorityGeneration
        state.update { it.copy(pagedContent = content.copy(loadingGroups = key == null, loadingTasks = setOfNotNull(key))) }
        job =
            scope.launch {
                try {
                    val result = reader.boundary(content, key, preceding, expected)
                    if (!owns(token, expected, content.query, authority)) return@launch
                    when (result) {
                        is Outcome.Failure -> fail(result.error)
                        is Outcome.Success -> acceptBoundary(result.value, preceding)
                    }
                } finally {
                    finish(token, authority)
                }
            }
    }

    private fun deferRefresh(previous: MyPlatePagedContent?): Boolean {
        if (job?.isActive != true || previous == null) return false
        pendingRefresh = true
        return true
    }

    private fun acceptBoundary(
        boundary: MyPlateBoundary,
        preceding: Boolean,
    ) {
        val latest = state.value.pagedContent ?: return
        val accepted = boundary.publish(latest, preceding)
        if (accepted == null) {
            fail(AppError.Network("Keep the visible rows in view, then retry the continuation."))
        } else {
            state.update { it.acceptedContent(accepted, latest) }
        }
    }

    private fun accept(result: Outcome<MyPlateRefresh>) {
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success -> {
                val previous = state.value.pagedContent?.takeIf { it.sameQuery(result.value.content.query) }
                val accepted = result.value.adoptViewport(previous)
                if (accepted == null) {
                    fail(AppError.Network("The visible My Plate window changed. Refresh to retry."))
                } else {
                    state.update {
                        it.acceptedContent(accepted, previous).copy(
                            agenda = null,
                            loading = false,
                            refreshing = false,
                            queryChanging = false,
                            error = null,
                        )
                    }
                }
            }
        }
    }

    private fun fail(error: AppError) {
        if (error is AppError.Conflict && error.code == "paging_collection_changed" && !staleRefreshUsed) {
            staleRefreshUsed = true
            pendingRefresh = true
            return
        }
        if (error is AppError.RateLimited) retryAt = nowMillis() + error.retryAfterMillis
        val denied = error.removesAgendaAccess()
        val missingAnchor = (error as? AppError.Conflict)?.code == "paging_anchor_missing"
        val invalidated = state.value.pagedContent?.invalidated == true || error.requiresAgendaRefresh() || missingAnchor
        state.update {
            if (denied) {
                it.retiredAuthority(error)
            } else {
                it.copy(
                    pagedContent = it.pagedContent?.copy(loadingGroups = false, loadingTasks = emptySet(), invalidated = invalidated),
                    loading = false,
                    refreshing = false,
                    error = error,
                )
            }
        }
    }

    fun rememberViewport(viewport: MyPlateViewport) {
        state.update { current ->
            val content = current.pagedContent ?: return@update current
            if (viewport.generation != current.readerGeneration) return@update current
            current.copy(pagedContent = content.withViewport(viewport))
        }
    }

    fun pinTask(
        key: String,
        taskId: Int,
    ): Boolean {
        val content = state.value.pagedContent ?: return false
        if (!myPlateNavigationReady(state.value, owner, content, key, taskId)) return false
        state.update { it.copy(pagedContent = it.pagedContent?.copy(taskPin = key to taskId)) }
        return true
    }

    fun clear() {
        generation.advance()
        job?.cancel()
        job = null
        pendingRefresh = false
        retryAt = 0
        state.update { it.copy(pagedContent = null, boardPage = MyPlateBoardPage(), queryChanging = false, myPlateOwner = owner) }
    }

    private fun owns(
        token: Long,
        expected: CollectionOwner,
        query: GroupedAgendaQuery,
        authority: Long,
    ): Boolean =
        generation.owns(token) &&
            state.value.authorityGeneration == authority &&
            owner == expected &&
            state.value.groupedQuery().copy(asOf = query.asOf) == query.copy(collectionVersion = null)

    private fun finish(
        token: Long,
        authority: Long,
    ) {
        if (!generation.owns(token)) return
        job = null
        if (pendingRefresh && state.value.authorityGeneration == authority) {
            pendingRefresh = false
            load(automatic = true)
        }
    }
}

internal fun MyPlateUiState.groupedQuery(): GroupedAgendaQuery =
    GroupedAgendaQuery(
        scope = if (allWorkspaces) AgendaScope.ALL else AgendaScope.CURRENT,
        workspaceId = selectedWorkspaceId,
        grouping = AgendaGrouping.valueOf(grouping.name),
        timeZoneId = ZoneId.systemDefault().id,
        asOf = Instant.now(),
        boardId = filters.board?.boardId,
        query = query,
        priority =
            filters.priority.priority
                ?.wireValue
                .orEmpty(),
        includeArchived = filters.includeArchived,
    )
