package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.CalendarPageRepository
import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageRead
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** One owned day window. Forward reads seek the retained tail; reverse reads seek before its head. */
internal class CalendarPagedLoader(
    private val repository: CalendarPageRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<CalendarUiState>,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val generation = GenerationGuard()
    private val reader = CalendarWindowReader(repository)
    private var job: Job? = null
    private var owner: CollectionOwner? = null
    private var workspace: Int? = null
    private var staleRefreshUsed = false
    private var pendingRefresh = false
    private var retryAt = 0L

    init {
        scope.launch {
            repository.collectionOwner.collect { next ->
                if (next != owner) {
                    owner = next
                    retire()
                    state.update { it.copy(calendarOwner = next) }
                    if (next != null) load(workspace)
                }
            }
        }
    }

    fun load(
        workspaceId: Int?,
        automatic: Boolean = false,
    ) {
        workspace = workspaceId
        val query = workspaceId?.let { calendarQuery(state.value, it) }
        val sameDay = calendarSameDay(state.value, query)
        pendingRefresh = sameDay && job?.isActive == true
        if (pendingRefresh || (sameDay && nowMillis() < retryAt)) return
        if (!sameDay) retryAt = 0
        val capturedOwner = owner
        if (query == null || capturedOwner == null) {
            retire()
            state.update { it.copy(workspaceId = workspaceId, loading = false) }
            return
        }
        startRead(query, capturedOwner, automatic)
    }

    private fun startRead(
        query: CalendarPageQuery,
        capturedOwner: CollectionOwner,
        automatic: Boolean,
    ) {
        val current = state.value.pagedContent
        val keep = current?.query == query
        val sameDay = keep && current?.date == state.value.selectedDate
        if (!automatic) staleRefreshUsed = false
        val token = generation.advance()
        job?.cancel()
        pendingRefresh = false
        val date = state.value.selectedDate
        val anchor =
            (
                current?.visibleTaskId ?: current
                    ?.page
                    ?.items
                    ?.firstOrNull()
                    ?.id
            ).takeIf { sameDay }
        val size =
            current
                ?.page
                ?.items
                ?.size
                ?.coerceAtLeast(CalendarWindowRetention.PAGE_SIZE)
                .takeIf { sameDay } ?: 50
        state.update {
            it.copy(
                workspaceId = query.workspaceId,
                agenda = it.agenda.takeIf { keep },
                pagedContent = current.takeIf { keep }?.copy(loading = false),
                loading = true,
                error = null,
                readerGeneration = token,
            )
        }
        job =
            scope.launch {
                try {
                    val result = reader.read(query, date, capturedOwner, anchor, size)
                    if (!owns(token, capturedOwner, query.workspaceId)) return@launch
                    acceptRead(query, date, result, anchor != null)
                } finally {
                    finish(token, capturedOwner, query.workspaceId)
                }
            }
    }

    fun rememberViewport(
        taskId: Int,
        offset: Int,
    ) {
        state.update { current ->
            val content = current.pagedContent ?: return@update current
            if (content.page.items.none { it.id == taskId }) return@update current
            current.copy(pagedContent = content.copy(visibleTaskId = taskId, visibleOffset = offset))
        }
    }

    fun next(preceding: Boolean = false) {
        val content = state.value.pagedContent ?: return
        if (!canContinue(state.value, content, preceding)) return
        if (job?.isActive == true || nowMillis() < retryAt) return
        val capturedOwner = owner ?: return
        val token = generation.current()
        state.update { it.copy(pagedContent = content.copy(loading = true)) }
        job =
            scope.launch {
                try {
                    val result = reader.boundary(content, preceding, capturedOwner)
                    if (owns(token, capturedOwner, content.query.workspaceId)) acceptNext(result, preceding)
                } finally {
                    finish(token, capturedOwner, content.query.workspaceId)
                }
            }
    }

    private suspend fun acceptRead(
        query: CalendarPageQuery,
        date: LocalDate,
        result: Outcome<CalendarPageRead>,
        anchored: Boolean,
    ) {
        if (result is Outcome.Failure && result.error is AppError.NotFound && anchored) {
            recoverAnchor(query, date)
            return
        }
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success -> publish(query, date, result.value)
        }
    }

    private suspend fun recoverAnchor(
        query: CalendarPageQuery,
        date: LocalDate,
    ) {
        // The same 404 may mean an absent anchor or lost authority. One fresh authority read is mandatory.
        val expected = owner ?: return
        val token = generation.current()
        val recovery = repository.read(query, date, expectedOwner = expected)
        if (!owns(token, expected, query.workspaceId)) return
        if (recovery is Outcome.Failure) {
            clearProtected()
            fail(recovery.error)
        } else {
            val recovered = (recovery as Outcome.Success).value
            if (recovered == CalendarPageRead.Changed) clearProtected()
            publish(query, date, recovered, recoveredAnchor = true)
        }
    }

    private fun publish(
        query: CalendarPageQuery,
        date: LocalDate,
        read: CalendarPageRead,
        recoveredAnchor: Boolean = false,
    ) {
        if (read == CalendarPageRead.Changed) {
            fail(calendarChanged())
            return
        }
        val view = read as CalendarPageRead.Paged
        val previous = state.value.pagedContent?.takeIf { it.query == query && it.date == date }
        val visible =
            if (recoveredAnchor) {
                view.tasks.items
                    .firstOrNull()
                    ?.id
            } else {
                previous?.visibleTaskId
            }
        val retained = CalendarWindowRetention.retain(view.tasks.items, visible, false)
        if (retained == null) {
            state.update { it.copy(loading = false) }
            return
        }
        val content =
            CalendarPagedContent(
                query,
                view.summary,
                date,
                view.tasks.copy(items = retained),
                hasEarlier = refreshHasEarlier(previous, retained, recoveredAnchor),
                visibleTaskId = visible,
                visibleOffset = if (recoveredAnchor) 0 else previous?.visibleOffset ?: 0,
            )
        state.update { it.copy(agenda = CalendarAgenda(retained), pagedContent = content, loading = false, error = null) }
    }

    private fun acceptNext(
        result: Outcome<CollectionPage<KanbanTask>>,
        preceding: Boolean,
    ) {
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success -> {
                val content = state.value.pagedContent ?: return
                if (result.value.collectionVersion != content.summary.collectionVersion) {
                    fail(calendarChanged())
                    return
                }
                val next = content.accept(result.value, preceding)
                if (next == null) {
                    state.update { it.copy(pagedContent = content.copy(loading = false)) }
                } else {
                    state.update { it.copy(pagedContent = next, agenda = CalendarAgenda(next.page.items), error = null) }
                }
            }
        }
    }

    private fun fail(error: AppError) {
        val changed = error is AppError.Conflict && error.code == "paging_collection_changed"
        if (changed && !staleRefreshUsed) {
            staleRefreshUsed = true
            job = null
            load(workspace, automatic = true)
            return
        }
        retryAt = if (error is AppError.RateLimited) nowMillis() + error.retryAfterMillis else 0
        if (error.removesAgendaAccess()) clearProtected()
        state.update {
            it.copy(
                pagedContent = it.pagedContent?.copy(loading = false, invalidated = error.requiresAgendaRefresh()),
                loading = false,
                error = error.message,
            )
        }
    }

    private fun owns(
        token: Long,
        expected: CollectionOwner,
        workspaceId: Int,
    ) = generation.owns(token) && owner == expected && workspace == workspaceId

    private fun finish(
        token: Long,
        expected: CollectionOwner,
        workspaceId: Int,
    ) {
        if (!owns(token, expected, workspaceId)) return
        job = null
        if (pendingRefresh) {
            pendingRefresh = false
            load(workspace)
        }
    }

    private fun clearProtected() {
        pendingRefresh = false
        state.update { it.copy(agenda = null, pagedContent = null, loading = false) }
    }

    private fun retire() {
        generation.advance()
        job?.cancel()
        job = null
        pendingRefresh = false
        staleRefreshUsed = false
        retryAt = 0
        clearProtected()
        state.update { it.copy(error = null) }
    }
}

internal fun calendarChanged(): AppError =
    AppError.Conflict("Calendar changed. Refresh to load the current days.", "paging_collection_changed")

private fun calendarSameDay(
    state: CalendarUiState,
    query: CalendarPageQuery?,
): Boolean = query != null && state.pagedContent?.query == query && state.pagedContent.date == state.selectedDate

private fun canContinue(
    state: CalendarUiState,
    content: CalendarPagedContent,
    preceding: Boolean,
): Boolean {
    val available = if (preceding) content.hasEarlier else content.hasMore
    return available && calendarWindowReady(state, content)
}

private fun refreshHasEarlier(
    previous: CalendarPagedContent?,
    retained: List<KanbanTask>,
    recovered: Boolean,
): Boolean {
    if (recovered || previous == null) return false
    return previous.hasEarlier ||
        retained.firstOrNull()?.id !=
        previous.page.items
            .firstOrNull()
            ?.id
}

private fun calendarQuery(
    state: CalendarUiState,
    workspaceId: Int,
): CalendarPageQuery {
    val cells = SchedulerMath.monthCells(state.month, CalendarPresentationPolicy.firstDayOfWeek(Locale.getDefault()))
    return CalendarPageQuery(workspaceId, cells.first(), cells.last().plusDays(1), ZoneId.systemDefault())
}
