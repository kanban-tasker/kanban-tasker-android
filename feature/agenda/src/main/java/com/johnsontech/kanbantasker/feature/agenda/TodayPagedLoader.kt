package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicLong

private const val INITIAL_LOAD_TIMEOUT_MILLIS = 20_000L

/** Two independently retained streams, one active read and one latest pending paired refresh. */
internal class TodayPagedLoader(
    private val repository: TodayPageRepository,
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<TodayUiState>,
    private val dayStart: () -> OffsetDateTime = { LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime() },
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val generation = GenerationGuard()
    private val reader = TodayWindowReader(repository)
    private var job: Job? = null
    private var owner: CollectionOwner? = null
    private var staleRefreshUsed = false
    private var pendingRefresh = false
    private var requestedQuery: TodayPageQuery? = null
    private var retryAt = 0L

    init {
        scope.launch {
            repository.collectionOwner.collect { next ->
                if (next != owner) {
                    owner = next
                    retire()
                    state.update { it.copy(todayOwner = next) }
                    if (next != null) load(false)
                }
            }
        }
    }

    fun load(
        retainContent: Boolean,
        automatic: Boolean = false,
    ) {
        val query = state.value.todayQuery(dayStart)
        // A throttled cold read has no published page to identify its query.
        val same = query != null && requestedQuery == query
        if (todayCoalesces(same, retainContent, job)) {
            pendingRefresh = true
            return
        }
        if (same && nowMillis() < retryAt) return
        if (!same) retryAt = 0
        val expected = owner
        if (query == null || expected == null) {
            retire()
            return
        }
        startRead(query, expected, retainContent && state.value.pagedContent?.query == query, automatic)
    }

    private fun startRead(
        query: TodayPageQuery,
        expected: CollectionOwner,
        keep: Boolean,
        automatic: Boolean,
    ) {
        if (!automatic) staleRefreshUsed = false
        requestedQuery = query
        val previous = state.value.pagedContent.takeIf { keep }
        val token = generation.advance()
        job?.cancel()
        pendingRefresh = false
        state.update {
            it.copy(
                agenda = it.agenda.takeIf { keep },
                pagedContent = previous?.copy(loading = emptySet()),
                loading = !keep,
                refreshing = keep,
                error = null,
                readerGeneration = token,
            )
        }
        job =
            scope.launch {
                try {
                    val result = reader.readInitialOrRetained(query, expected, previous, nowMillis)
                    if (!owns(token, expected, query)) return@launch
                    if (result is Outcome.Failure && result.error is AppError.NotFound && previous != null) {
                        recoverAnchor(query, token, expected)
                    } else {
                        accept(result, query)
                    }
                } finally {
                    finish(token, expected, query)
                }
            }
    }

    fun rememberViewport(
        kind: TodaySectionKind,
        taskId: Int,
        offset: Int,
    ) {
        val section = kind.pageSection() ?: return
        state.update { current ->
            val content = current.pagedContent ?: return@update current
            if (content.page(section).items.none { it.id == taskId }) return@update current
            val position = content.position(section).copy(visibleTaskId = taskId, visibleOffset = offset)
            current.copy(pagedContent = content.copy(windows = content.windows + (section to position)))
        }
    }

    fun next(
        kind: TodaySectionKind,
        preceding: Boolean = false,
    ) {
        val (section, content) = todayContinuation(state.value, kind) ?: return
        if (content.query != state.value.todayQuery(dayStart)) {
            load(false)
            return
        }
        if (!todayReady(state.value, content, section, preceding) || job.readBlocked(retryAt, nowMillis())) return
        val expected = owner ?: return
        val token = generation.current()
        state.update { it.copy(pagedContent = content.copy(loading = setOf(section))) }
        job =
            scope.launch {
                try {
                    val result = reader.boundary(content, section, preceding, expected)
                    if (!owns(token, expected, content.query)) return@launch
                    if (result is Outcome.Failure && result.error is AppError.NotFound) {
                        recoverAnchor(content.query, token, expected)
                    } else {
                        acceptNext(section, result, preceding)
                    }
                } finally {
                    finish(token, expected, content.query)
                }
            }
    }

    private suspend fun recoverAnchor(
        query: TodayPageQuery,
        token: Long,
        expected: CollectionOwner,
    ) {
        // A missing anchor and denied collection share 404. Only a fresh owned read may establish authority.
        val result = repository.read(query, expectedOwner = expected)
        if (!owns(token, expected, query)) return
        if (result is Outcome.Failure || (result as Outcome.Success).value == TodayPageRead.Changed) clearProtected()
        accept(result, query, recovered = true)
    }

    private fun accept(
        result: Outcome<TodayPageRead>,
        query: TodayPageQuery,
        recovered: Boolean = false,
    ) {
        when (result) {
            is Outcome.Failure -> fail(result.error)
            is Outcome.Success ->
                when (val read = result.value) {
                    TodayPageRead.Changed -> fail(todayChanged())
                    is TodayPageRead.Paged -> publish(query, read, recovered)
                }
        }
    }

    private fun publish(
        query: TodayPageQuery,
        read: TodayPageRead.Paged,
        recovered: Boolean,
    ) {
        val previous = state.value.pagedContent?.takeIf { it.query == query && !recovered }
        var content = TodayPagedContent(query, read)
        for (section in TodayTaskPageSection.entries) {
            val prior = previous?.position(section)
            val visible = prior?.visibleTaskId
            val rows = CalendarWindowRetention.retain(content.page(section).items, visible, false)
            if (rows == null) {
                // User scrolled above the held anchor. Retain coherent rows, queue only one latest-anchor read.
                pendingRefresh = true
                state.update { it.copy(loading = false, refreshing = false) }
                return
            }
            val earlier =
                previous != null &&
                    (
                        prior?.hasEarlier == true ||
                            rows.firstOrNull()?.id !=
                            previous
                                .page(section)
                                .items
                                .firstOrNull()
                                ?.id
                    )
            val position = TodayWindowPosition(earlier, content.page(section).nextCursor != null, visible, prior?.visibleOffset ?: 0)
            content = content.copy(read = content.read.withPage(section, content.page(section).copy(items = rows)))
            content = content.copy(windows = content.windows + (section to position))
        }
        state.update { it.copy(agenda = content.agenda, pagedContent = content, loading = false, refreshing = false, error = null) }
    }

    private fun acceptNext(
        section: TodayTaskPageSection,
        result: Outcome<CollectionPage<KanbanTask>>,
        preceding: Boolean,
    ) {
        when (result) {
            is Outcome.Failure -> fail(result.error, section)
            is Outcome.Success -> {
                val content = state.value.pagedContent ?: return
                if (result.value.collectionVersion != content.read.summary.collectionVersion) {
                    fail(todayChanged(), section)
                    return
                }
                val next = content.accept(section, result.value, preceding) ?: content.copy(loading = emptySet())
                state.update { it.copy(agenda = next.agenda, pagedContent = next) }
            }
        }
    }

    private fun fail(
        error: AppError,
        section: TodayTaskPageSection? = null,
    ) {
        if (error is AppError.Conflict && error.code == "paging_collection_changed" && !staleRefreshUsed) {
            staleRefreshUsed = true
            job = null
            load(true, automatic = true)
            return
        }
        retryAt = if (error is AppError.RateLimited) nowMillis() + error.retryAfterMillis else 0
        if (error.removesAgendaAccess()) clearProtected()
        state.update {
            it.copy(
                loading = false,
                refreshing = false,
                error = error,
                pagedContent =
                    it.pagedContent?.copy(
                        loading = emptySet(),
                        invalidated = it.pagedContent.invalidated || error.requiresAgendaRefresh(),
                        errors = if (section == null) it.pagedContent.errors else it.pagedContent.errors + (section to error),
                        readFailure = if (section == null) error else it.pagedContent.readFailure,
                    ),
            )
        }
    }

    private fun owns(
        token: Long,
        expected: CollectionOwner,
        query: TodayPageQuery,
    ) = generation.owns(token) && owner == expected && state.value.todayQuery(dayStart) == query

    private fun finish(
        token: Long,
        expected: CollectionOwner,
        query: TodayPageQuery,
    ) {
        if (!generation.owns(token) || owner != expected) return
        job = null
        if (state.value.todayQuery(dayStart) != query) {
            load(false)
        } else if (pendingRefresh) {
            pendingRefresh = false
            load(true)
        }
    }

    private fun clearProtected() {
        pendingRefresh = false
        state.update {
            it.copy(
                agenda = null,
                pagedContent = null,
                loading = false,
                refreshing = false,
                quickTask = TodayQuickTaskState(),
                boardRequirement = null,
                navigationIntent = null,
            )
        }
    }

    private fun retire() {
        generation.advance()
        job?.cancel()
        job = null
        staleRefreshUsed = false
        requestedQuery = null
        retryAt = 0
        clearProtected()
        state.update { it.copy(error = null) }
    }
}

private suspend fun TodayWindowReader.readInitialOrRetained(
    query: TodayPageQuery,
    expected: CollectionOwner,
    previous: TodayPagedContent?,
    nowMillis: () -> Long,
): Outcome<TodayPageRead> {
    // Retained windows may refill several pages; the empty-screen deadline
    // applies only to the initial read, never to mutations or that refill.
    if (previous != null) return read(query, expected, previous)
    // One section can report a throttle while the other stalls. Keep only this
    // attempt's latest expiry so waiting does not restart a full Retry-After.
    val retryAt = AtomicLong(Long.MIN_VALUE)
    val result =
        withTimeoutOrNull(INITIAL_LOAD_TIMEOUT_MILLIS) {
            read(query, expected, null) { delay ->
                val expiry = nowMillis() + delay
                retryAt.updateAndGet { maxOf(it, expiry) }
            }
        }
    val expiry = retryAt.get()
    val rateLimited = result is Outcome.Failure && result.error is AppError.RateLimited
    if (expiry != Long.MIN_VALUE && (result == null || rateLimited)) {
        return Outcome.Failure(AppError.RateLimited((expiry - nowMillis()).coerceAtLeast(0)))
    }
    return result ?: Outcome.Failure(AppError.Network("Today is taking longer than expected to load. Please try again."))
}

private fun TodayUiState.todayQuery(dayStart: () -> OffsetDateTime): TodayPageQuery? =
    selectedWorkspaceId?.let {
        TodayPageQuery(if (allWorkspaces) AgendaScope.ALL else AgendaScope.CURRENT, it, dayStart())
    }

private fun todayReady(
    state: TodayUiState,
    content: TodayPagedContent,
    section: TodayTaskPageSection,
    preceding: Boolean,
): Boolean {
    val position = content.position(section)
    val available = if (preceding) position.hasEarlier else position.hasMore
    return available &&
        !content.invalidated &&
        content.readFailure == null &&
        section !in content.errors &&
        !state.loading &&
        !state.refreshing
}

private fun todayCoalesces(
    same: Boolean,
    retain: Boolean,
    job: Job?,
): Boolean = same && retain && job?.isActive == true

private fun Job?.readBlocked(
    retryAt: Long,
    now: Long,
): Boolean = this?.isActive == true || now < retryAt

private fun todayContinuation(
    state: TodayUiState,
    kind: TodaySectionKind,
): Pair<TodayTaskPageSection, TodayPagedContent>? {
    val section = kind.pageSection() ?: return null
    return state.pagedContent?.let { section to it }
}

internal fun todayChanged(): AppError =
    AppError.Conflict("Today changed. Refresh to load the current sections.", "paging_collection_changed")

internal fun TodaySectionKind.pageSection(): TodayTaskPageSection? =
    when (this) {
        TodaySectionKind.DUE_TODAY -> TodayTaskPageSection.DUE
        TodaySectionKind.OVERDUE, TodaySectionKind.ATTENTION -> TodayTaskPageSection.OVERDUE
        else -> null
    }
