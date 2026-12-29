package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ScheduleFacet
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SchedulerFacetState(
    val query: String = "",
    val page: CollectionPage<ScheduleFacet>? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val invalidated: Boolean = false,
    val visitedCursors: Set<String> = emptySet(),
)

internal class SchedulerFacetPager(
    private val repository: SchedulePageRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<SchedulerUiState>,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var projectionId: String? = null
    private val jobs = mutableMapOf<ScheduleFacetKind, Job>()
    private val generations = mutableMapOf<ScheduleFacetKind, Long>()
    private var retryAtMillis = 0L

    fun open() {
        val id = state.value.pagedContent?.projectionId ?: return
        if (state.value.pagedContent?.summary == null) return
        if (projectionId != id) {
            reset()
            projectionId = id
        }
        ScheduleFacetKind.entries.filter { state.value.facetPages[it] == null }.forEach { search(it, "") }
    }

    fun reset() {
        jobs.values.forEach(Job::cancel)
        jobs.clear()
        projectionId = null
        state.update { it.copy(facetPages = emptyMap()) }
    }

    fun search(
        kind: ScheduleFacetKind,
        value: String,
    ) {
        val id = projectionId ?: return
        if (retryAtMillis > now()) return
        jobs[kind]?.cancel()
        val token = (generations[kind] ?: 0) + 1
        generations[kind] = token
        val query = value.trim().take(500)
        update(kind, SchedulerFacetState(query = query, loading = true))
        jobs[kind] = scope.launch { read(id, kind, query, null, token) }
    }

    fun next(kind: ScheduleFacetKind) {
        val id = projectionId ?: return
        val current = state.value.facetPages[kind] ?: return
        if (current.loading || current.invalidated || retryAtMillis > now()) return
        val cursor = current.page?.nextCursor ?: return
        update(kind, current.copy(loading = true, error = null))
        jobs[kind] = scope.launch { read(id, kind, current.query, cursor, generations[kind] ?: 0) }
    }

    private suspend fun read(
        id: String,
        kind: ScheduleFacetKind,
        query: String,
        cursor: String?,
        token: Long,
    ) {
        val result = repository.facets(id, kind, query, cursor)
        if (projectionId != id || generations[kind] != token || state.value.pagedContent?.projectionId != id) return
        val current = state.value.facetPages[kind] ?: return
        when (result) {
            is Outcome.Success -> accept(kind, current, result.value, cursor)
            is Outcome.Failure -> {
                val error = result.error
                if (error is AppError.RateLimited) retryAtMillis = now() + error.retryAfterMillis
                if (result.error.removesAgendaAccess()) {
                    reset()
                    state.update {
                        it.copy(
                            agenda = null,
                            pagedContent = null,
                            filterOptions = SchedulerFilterOptions(),
                            error = result.error.message,
                        )
                    }
                } else {
                    update(
                        kind,
                        current.copy(loading = false, error = result.error.message, invalidated = result.error.requiresAgendaRefresh()),
                    )
                }
            }
        }
    }

    private fun accept(
        kind: ScheduleFacetKind,
        current: SchedulerFacetState,
        page: CollectionPage<ScheduleFacet>,
        cursor: String?,
    ) {
        val visited = current.visitedCursors + listOfNotNull(cursor)
        if (page.collectionVersion !=
            state.value.pagedContent
                ?.summary
                ?.collectionVersion ||
            page.nextCursor in visited
        ) {
            update(
                kind,
                current.copy(loading = false, invalidated = true, error = "Schedule changed. Refresh the schedule to load filter choices."),
            )
            return
        }
        val combined =
            if (cursor == null) {
                page
            } else {
                page.copy(
                    items = (current.page!!.items + page.items).distinctBy { it.boardId?.toString() ?: it.value.lowercase() },
                    totalCount = current.page.totalCount,
                )
            }
        update(kind, current.copy(page = combined, loading = false, error = null, visitedCursors = visited))
        state.update {
            it.copy(
                filterOptions = it.filterOptions.withFacet(kind, combined.items, setOfNotNull(it.filters.boardId, it.draftFilters.boardId)),
            )
        }
    }

    private fun update(
        kind: ScheduleFacetKind,
        value: SchedulerFacetState,
    ) {
        state.update { it.copy(facetPages = it.facetPages + (kind to value)) }
    }
}

private fun SchedulerFilterOptions.withFacet(
    kind: ScheduleFacetKind,
    values: List<ScheduleFacet>,
    selectedBoards: Set<Int>,
): SchedulerFilterOptions =
    when (kind) {
        ScheduleFacetKind.BOARDS ->
            copy(
                boards =
                    (
                        values.mapNotNull { value -> value.boardId?.let { SchedulerBoardOption(it, value.value, value.workspaceId) } } +
                            boards.filter { it.id in selectedBoards }
                    ).distinctBy { it.id },
            )
        ScheduleFacetKind.COLUMNS -> copy(columns = values.map { it.value })
        ScheduleFacetKind.TAGS -> copy(tags = values.map { it.value })
        ScheduleFacetKind.PRIORITIES -> copy(priorities = values.map { it.value })
    }
