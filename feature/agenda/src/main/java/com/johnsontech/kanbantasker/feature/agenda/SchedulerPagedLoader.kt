package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleDaysSummary
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.ZoneId

internal class SchedulerPagedLoader(
    private val repository: SchedulePageRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<SchedulerUiState>,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val generation = GenerationGuard()
    private var job: Job? = null
    private var staleRefreshUsed = false

    fun cancel() {
        generation.advance()
        job?.cancel()
        state.update { it.copy(loading = false, pagedContent = it.pagedContent?.copy(loadingMore = false)) }
    }

    fun refresh(automatic: Boolean = false) {
        val current = state.value.withCalendarZone(zone())
        state.value = current
        if (!current.active) return
        val request = current.pagedRequest(current.zoneId)
        if (current.pagedContent?.request == request && current.pagedContent.retryAtMillis > now()) return
        val token = generation.advance()
        job?.cancel()
        if (!automatic) staleRefreshUsed = false
        if (!current.allWorkspaces && current.selectedWorkspaceId == null) {
            state.update { it.copy(agenda = null, pagedContent = null, loading = false, error = null) }
            return
        }
        if (request.query.from.isEqual(request.query.to)) {
            state.update {
                it.copy(agenda = request.agenda(emptyList()), pagedContent = SchedulerPagedContent(request), loading = false, error = null)
            }
            return
        }
        val pending = current.pagedContent?.takeIf { it.pendingFor(request) }
        beginRefresh(current, request, pending)
        job = scope.launch { load(request, pending?.projectionId, token) }
    }

    private fun beginRefresh(
        current: SchedulerUiState,
        request: SchedulerPagedRequest,
        pending: SchedulerPagedContent?,
    ) {
        val month = current.pagedContent?.takeIf { it.retainMonthFor(request) }
        val content = pending ?: month?.copy(request = request, page = null, visitedCursors = emptySet()) ?: SchedulerPagedContent(request)
        state.update {
            it.copy(agenda = month?.let { request.agenda(emptyList()) }, pagedContent = content, loading = true, error = null)
        }
    }

    fun next() {
        val content = state.value.pagedContent ?: return
        if (content.request.query.zoneId != zone()) {
            refresh()
            return
        }
        val cursor = content.page?.nextCursor ?: return
        if (state.value.loading || content.cannotContinue(now())) return
        val token = generation.current()
        state.update { it.copy(pagedContent = content.copy(loadingMore = true), error = null) }
        job =
            scope.launch {
                val page = readPage(content, cursor)
                if (owns(token, content.request)) acceptNext(content, cursor, page)
            }
    }

    private suspend fun load(
        request: SchedulerPagedRequest,
        projectionId: String?,
        token: Long,
    ) {
        var result = repository.read(request.query, projectionId)
        if (!owns(token, request)) return
        if (result is Outcome.Success && result.value is SchedulePageRead.Preparing) {
            result = awaitPreparation(request, result.value as SchedulePageRead.Preparing, token)
        }
        if (!owns(token, request)) return
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success -> acceptRead(request, result.value, token)
        }
    }

    private suspend fun awaitPreparation(
        request: SchedulerPagedRequest,
        initial: SchedulePageRead.Preparing,
        token: Long,
    ): Outcome<SchedulePageRead> =
        SchedulePreparationAwaiter(repository).await(request.query, initial) { progress ->
            if (owns(token, request)) {
                state.update {
                    it.copy(pagedContent = SchedulerPagedContent(request, progress.projectionId, preparation = progress))
                }
            }
        }

    private suspend fun acceptRead(
        request: SchedulerPagedRequest,
        read: SchedulePageRead,
        token: Long,
    ) {
        when (read) {
            is SchedulePageRead.Preparing ->
                state.update {
                    it.copy(
                        loading = false,
                        pagedContent =
                            SchedulerPagedContent(
                                request,
                                read.preparation.projectionId,
                                preparation = read.preparation,
                                retryAtMillis = now() + read.retryAfterMillis,
                            ),
                    )
                }
            is SchedulePageRead.Ready -> ready(request, read, token)
        }
    }

    private suspend fun ready(
        request: SchedulerPagedRequest,
        ready: SchedulePageRead.Ready,
        token: Long,
    ) {
        val result = repository.days(ready.projectionId, request.days)
        if (!owns(token, request)) return
        if (result is Outcome.Failure) {
            fail(result.error)
            return
        }
        val summary = (result as Outcome.Success).value
        val selected = request.selectedDay
        if (selected != null && !selected.existsIn(request.days.zoneId)) {
            val emptyPage = CollectionPage<ScheduleOccurrence>(emptyList(), null, summary.collectionVersion, 0)
            acceptReady(request, ready.projectionId, summary.copy(counts = summary.counts + (selected to 0)), emptyPage)
            return
        }
        val page =
            if (selected == null) Outcome.Success(ready.page) else repository.dayPage(ready.projectionId, request.days, selected, null)
        if (!owns(token, request)) return
        when (page) {
            is Outcome.Failure -> fail(page.error)
            is Outcome.Success -> acceptReady(request, ready.projectionId, summary, page.value)
        }
    }

    private fun acceptReady(
        request: SchedulerPagedRequest,
        projectionId: String,
        summary: ScheduleDaysSummary,
        page: CollectionPage<ScheduleOccurrence>,
    ) {
        val countMismatch = request.selectedDay != null && page.totalCount != summary.counts[request.selectedDay]
        if (summary.projectionId != projectionId || page.collectionVersion != summary.collectionVersion || countMismatch) {
            fail(scheduleChanged())
            return
        }
        state.update {
            it.copy(
                loading = false,
                error = null,
                pagedContent = SchedulerPagedContent(request, summary.projectionId, summary, page),
                agenda = request.agenda(page.items),
            )
        }
    }

    private fun owns(
        token: Long,
        request: SchedulerPagedRequest,
    ): Boolean = generation.owns(token) && request.query.zoneId == zone()

    private suspend fun readPage(
        content: SchedulerPagedContent,
        cursor: String,
    ): Outcome<CollectionPage<ScheduleOccurrence>> {
        val id = requireNotNull(content.projectionId)
        val date = content.request.selectedDay
        if (date != null) return repository.dayPage(id, content.request.days, date, cursor)
        return when (val result = repository.read(content.request.query, id, cursor)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                val ready = result.value as? SchedulePageRead.Ready
                if (ready == null) Outcome.Failure(scheduleChanged()) else Outcome.Success(ready.page)
            }
        }
    }

    private fun acceptNext(
        content: SchedulerPagedContent,
        cursor: String,
        result: Outcome<CollectionPage<ScheduleOccurrence>>,
    ) {
        if (result is Outcome.Failure) {
            fail(result.error)
            return
        }
        val page = (result as Outcome.Success).value
        val visited = content.visitedCursors + cursor
        if (page.collectionVersion != content.summary?.collectionVersion || page.nextCursor in visited) {
            fail(scheduleChanged())
            return
        }
        val merged = page.copy(items = (content.page!!.items + page.items).distinctBy { it.id }, totalCount = content.page.totalCount)
        state.update {
            it.copy(
                pagedContent = content.copy(page = merged, loadingMore = false, visitedCursors = visited),
                agenda = content.request.agenda(merged.items),
            )
        }
    }

    private fun fail(error: AppError) {
        if (error is AppError.Conflict && error.code == "paging_collection_changed" && !staleRefreshUsed) {
            staleRefreshUsed = true
            state.update { it.copy(pagedContent = it.pagedContent?.copy(invalidated = true, retryAtMillis = 0)) }
            refresh(automatic = true)
            return
        }
        val denied = error.removesAgendaAccess()
        state.update {
            it.copy(
                loading = false,
                error = error.message,
                agenda = it.agenda.takeUnless { denied },
                filterOptions = if (denied) SchedulerFilterOptions() else it.filterOptions,
                facetPages = if (denied) emptyMap() else it.facetPages,
                pagedContent =
                    it.pagedContent?.takeUnless { denied }?.copy(
                        loadingMore = false,
                        invalidated = error.requiresAgendaRefresh(),
                        retryAtMillis = if (error is AppError.RateLimited) now() + error.retryAfterMillis else 0,
                    ),
            )
        }
    }
}

private fun SchedulerPagedRequest.agenda(items: List<ScheduleOccurrence>): ScheduleAgenda =
    ScheduleAgenda(InstantValue(query.from.toInstant()), InstantValue(query.to.toInstant()), items)

private fun scheduleChanged(): AppError =
    AppError.Conflict("Schedule changed. Refresh to load its current results.", "paging_collection_changed")
