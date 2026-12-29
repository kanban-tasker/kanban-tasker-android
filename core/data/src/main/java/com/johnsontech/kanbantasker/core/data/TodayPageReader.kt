package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageOrder
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayPageSummary
import com.johnsontech.kanbantasker.core.model.TodayTaskPageQuery
import com.johnsontech.kanbantasker.core.model.TodayTaskPageSection
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.TodaySummaryWire
import com.johnsontech.kanbantasker.core.network.endsPageAccess
import com.johnsontech.kanbantasker.core.network.pageRetryDelayMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal class TodayPageReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun read(
        query: TodayPageQuery,
        anchors: TodayWindowAnchors = TodayWindowAnchors(),
        onThrottleMillis: (Long) -> Unit = {},
        ensureCurrent: () -> Unit = {},
    ): TodayPageRead {
        requireCapabilities(query, ensureCurrent)
        val bundle = query.acceptsBundle(anchors)
        val parameters = if (bundle) query.parameters() + ("includeTaskBootstrap" to "true") else query.parameters()
        val summary = readAgendaSummary(ensureCurrent, initial = bundle) { api.todaySummary(parameters) }
        require(summary.collectionVersion.isNotBlank() && summary.dueTodayCount >= 0 && summary.overdueCount >= 0)
        require(listOf(summary.upcoming.size, summary.highPriority.size, summary.listItemsDueToday.size).all { it <= 8 })
        ensureCurrent()
        val initial = if (bundle) summary.completePages(query) else null
        val (due, overdue) = initial ?: firstPages(query, anchors, onThrottleMillis, ensureCurrent)
        ensureCurrent()
        if (due.collectionVersion != summary.collectionVersion || overdue.collectionVersion != summary.collectionVersion) {
            return TodayPageRead.Changed
        }
        require(due.totalCount == summary.dueTodayCount && overdue.totalCount == summary.overdueCount)
        return TodayPageRead.Paged(
            TodayPageSummary(
                summary.upcoming,
                summary.highPriority,
                summary.listItemsDueToday,
                summary.dueTodayCount,
                summary.overdueCount,
                summary.collectionVersion,
            ),
            due,
            overdue,
        )
    }

    private suspend fun firstPages(
        query: TodayPageQuery,
        anchors: TodayWindowAnchors,
        onThrottleMillis: (Long) -> Unit,
        ensureCurrent: () -> Unit,
    ): Pair<CollectionPage<KanbanTask>, CollectionPage<KanbanTask>> {
        val due = TodayTaskPageQuery(query, TodayTaskPageSection.DUE, anchorTaskId = anchors.due)
        val overdue = TodayTaskPageQuery(query, TodayTaskPageSection.OVERDUE, anchorTaskId = anchors.overdue)
        // Preserve widget ordering and sequential recovery of retained viewport anchors.
        if (query.order == TodayPageOrder.WIDGET || anchors.due != null || anchors.overdue != null) {
            val first = next(due)
            ensureCurrent()
            return first to next(overdue)
        }
        return coroutineScope {
            val pair = listOf(due, overdue).map { async { readSection(it, onThrottleMillis, ensureCurrent) } }.awaitAll()
            // Both requests share one admission and deadline. A throttle takes precedence over a transient sibling error.
            pair.mapNotNull { it.exceptionOrNull() }.maxByOrNull { it.pageRetryDelayMillis() }?.let { throw it }
            pair[0].getOrThrow() to pair[1].getOrThrow()
        }
    }

    private suspend fun readSection(
        request: TodayTaskPageQuery,
        onThrottleMillis: (Long) -> Unit,
        ensureCurrent: () -> Unit,
    ): Result<CollectionPage<KanbanTask>> {
        ensureCurrent()
        val result = runCatching { next(request) }
        ensureCurrent()
        // Never let a faster transport failure mask revocation or postpone clearing protected content.
        return result.onFailure {
            if (it !is Exception || it is CancellationException || it.endsPageAccess()) throw it
            val delay = it.pageRetryDelayMillis()
            if (delay > 0) onThrottleMillis(delay)
        }
    }

    private suspend fun requireCapabilities(
        query: TodayPageQuery,
        ensureCurrent: () -> Unit,
    ) {
        val widgetSupported = query.order != TodayPageOrder.WIDGET || capabilities.supportsOptional("agenda-widget-order")
        ensureCurrent()
        val supported = widgetSupported && capabilities.supports("agenda-summary")
        ensureCurrent()
        check(supported) { "This backend does not support the required Today paging contract." }
        check(capabilities.supports("agenda-tasks"))
        ensureCurrent()
        if (query.order == TodayPageOrder.DEFAULT) {
            check(capabilities.supports("agenda-task-anchors") && capabilities.supports("agenda-task-before-anchors"))
            ensureCurrent()
        }
    }

    suspend fun next(request: TodayTaskPageQuery): CollectionPage<KanbanTask> {
        val query = request.today
        val cursor = request.cursor
        val limit = if (query.order == TodayPageOrder.WIDGET) 8 else 50
        val parameters = query.parameters().toMutableMap()
        parameters["pageSize"] = limit.toString()
        if (query.order == TodayPageOrder.WIDGET) parameters["order"] = "widget"
        cursor?.let { parameters["cursor"] = it }
        request.anchorTaskId?.let { parameters["anchorTaskId"] = it.toString() }
        request.beforeTaskId?.let { parameters["beforeTaskId"] = it.toString() }
        // Legacy Today pins the protected cursor/returned version, not the Home-only query revision.
        val page = api.agendaTasksPage(request.section.wireValue, parameters)
        require(page.collectionVersion.isNotBlank() && page.items.size <= limit)
        require(cursor != null || page.totalCount != null)
        require(page.nextCursor == null || page.nextCursor != cursor)
        return page.mapped(request)
    }
}

private fun TodayPageQuery.acceptsBundle(anchors: TodayWindowAnchors): Boolean =
    order == TodayPageOrder.DEFAULT && anchors == TodayWindowAnchors()

// Reject incomplete or cross-scope snapshots as a unit. Separate reads still pass
// through the existing throttle, version, membership and account-generation fences.
private fun TodaySummaryWire.completePages(query: TodayPageQuery): Pair<CollectionPage<KanbanTask>, CollectionPage<KanbanTask>>? {
    val due = taskBootstrap?.dueToday ?: return null
    val late = taskBootstrap?.overdue ?: return null
    val complete =
        dueTodayCount.toLong() + overdueCount <= 50 &&
            due.complete(dueTodayCount, collectionVersion) &&
            late.complete(overdueCount, collectionVersion)
    val ids = (due.items + late.items).map { it.id }
    if (!complete || ids.toSet().size != ids.size) return null
    return try {
        due.mapped(TodayTaskPageQuery(query, TodayTaskPageSection.DUE)) to
            late.mapped(TodayTaskPageQuery(query, TodayTaskPageSection.OVERDUE))
    } catch (_: IllegalArgumentException) {
        // Discard both optional pages and validate the regular responses instead.
        null
    }
}

private fun CollectionPageWire<KanbanTask>.complete(
    count: Int,
    version: String,
): Boolean {
    val unpaged = nextCursor == null && !isAnchoredWindow && totalCount == count && items.size == count
    val hasTagData = tagDisplay != null || items.none { !it.tags.isNullOrBlank() }
    return unpaged && hasTagData && collectionVersion == version
}

private fun CollectionPageWire<KanbanTask>.mapped(request: TodayTaskPageQuery): CollectionPage<KanbanTask> {
    validateTodayTasks(this, request)
    val display = TagDisplayMapper(tagDisplay)
    return CollectionPage(
        items.map { it.copy(tagDisplay = display.resolve(it.workspaceId, it.tags)) },
        nextCursor,
        collectionVersion,
        totalCount,
    )
}

private fun validateTodayTasks(
    page: CollectionPageWire<KanbanTask>,
    request: TodayTaskPageQuery,
) {
    require(page.items.all { it.id > 0 && it.boardId > 0 && (it.workspaceId ?: 0) > 0 })
    if (request.today.scope == AgendaScope.CURRENT) require(page.items.all { it.workspaceId == request.today.workspaceId })
    require(
        page.items
            .map { it.id }
            .toSet()
            .size == page.items.size,
    )
    require(page.items.isNotEmpty() || page.nextCursor == null)
    validateTodaySeek(page, request)
}

private fun validateTodaySeek(
    page: CollectionPageWire<KanbanTask>,
    request: TodayTaskPageQuery,
) {
    require((request.anchorTaskId == null && request.beforeTaskId == null) || page.isAnchoredWindow)
    require(request.cursor != null || request.anchorTaskId == null || page.items.firstOrNull()?.id == request.anchorTaskId)
    require(request.beforeTaskId == null || page.items.none { it.id == request.beforeTaskId })
}

private fun TodayPageQuery.parameters(): Map<String, String> =
    mapOf("scope" to scope.name.lowercase(), "workspaceId" to workspaceId.toString(), "date" to dayStart.toString())
