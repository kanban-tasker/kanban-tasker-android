package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AgendaBoardOption
import com.johnsontech.kanbantasker.core.model.AgendaBoardWindowQuery
import com.johnsontech.kanbantasker.core.model.AgendaGroupPreview
import com.johnsontech.kanbantasker.core.model.AgendaGroupSummary
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.GroupedAgendaSummaryWire
import com.johnsontech.kanbantasker.core.network.GroupedAgendaViewWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class GroupedAgendaReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun boards(
        query: AgendaQuery,
        cursor: String?,
        ensureCurrent: () -> Unit = {},
    ): CollectionPage<AgendaBoardOption> {
        check(capabilities.supports("agenda-boards"))
        ensureCurrent()
        val parameters =
            buildMap {
                put("scope", query.scope.name.lowercase())
                query.workspaceId?.let { put("workspaceId", it.toString()) }
                query.query?.let { put("query", it) }
                cursor?.let { put("cursor", it) }
                put("pageSize", "50")
            }
        val page = api.agendaBoardsPage(parameters)
        ensureCurrent()
        require(page.collectionVersion.isNotBlank() && page.items.size <= 50)
        require(cursor != null || page.totalCount != null)
        require(page.nextCursor == null || page.nextCursor != cursor)
        return CollectionPage(
            page.items.map { AgendaBoardOption(it.id, it.workspaceId, it.workspaceName, it.name) },
            page.nextCursor,
            page.collectionVersion,
            page.totalCount,
        )
    }

    suspend fun view(
        query: GroupedAgendaQuery,
        cursor: String?,
        ensureCurrent: () -> Unit = {},
    ): GroupedAgendaRead {
        requireWindows(ensureCurrent)
        val parameters = query.parameters(cursor)
        val response = readAgendaSummary(ensureCurrent, initial = query.isInitialView(cursor)) { api.groupedAgendaView(parameters) }
        ensureCurrent()
        response.previews.forEach { validateTaskScope(it.tasks.items, query) }
        return response.toDomain(query.collectionVersion)
    }

    suspend fun tasks(
        query: GroupedAgendaQuery,
        groupKey: String,
        cursor: String?,
        ensureCurrent: () -> Unit = {},
    ): CollectionPage<KanbanTask> {
        require(!query.collectionVersion.isNullOrBlank())
        requireWindows(ensureCurrent)
        val page = api.groupedAgendaTasks(query.parameters(cursor) + ("groupKey" to groupKey))
        ensureCurrent()
        validatePage(page, query.pageSize, cursor, query.collectionVersion)
        validateTaskScope(page.items, query)
        validateSeek(page, cursor, query.anchorTaskId, query.beforeTaskId) { it.id }
        require(
            page.items
                .map { it.id }
                .distinct()
                .size == page.items.size,
        )
        return page.toDomain()
    }

    suspend fun summary(
        query: GroupedAgendaQuery,
        ensureCurrent: () -> Unit = {},
    ): GroupedAgendaSummary {
        requireWindows(ensureCurrent)
        val response = api.groupedAgendaSummary(query.parameters(null))
        ensureCurrent()
        response.validate(query.collectionVersion)
        return response.toDomain()
    }

    suspend fun groups(
        query: GroupedAgendaQuery,
        cursor: String?,
        ensureCurrent: () -> Unit = {},
    ): CollectionPage<AgendaGroupSummary> {
        requireWindows(ensureCurrent)
        val page = api.groupedAgendaGroups(query.parameters(cursor))
        ensureCurrent()
        validatePage(page, query.pageSize, cursor, query.collectionVersion)
        require(page.items.all { it.key.isNotEmpty() && it.totalCount >= 0 })
        require(
            page.items
                .map { it.key }
                .distinct()
                .size == page.items.size,
        )
        validateSeek(page, cursor, query.anchorGroupKey, query.beforeGroupKey) { it.key }
        return CollectionPage(
            page.items.map {
                AgendaGroupSummary(it.key, it.title, it.totalCount, it.workspaceId, it.boardId)
            },
            page.nextCursor,
            page.collectionVersion,
            page.totalCount,
        )
    }

    suspend fun boardWindow(
        request: AgendaBoardWindowQuery,
        cursor: String?,
        ensureCurrent: () -> Unit = {
        },
    ): CollectionPage<AgendaBoardOption> {
        requireWindows(ensureCurrent)
        check(capabilities.supports("agenda-boards"))
        ensureCurrent()
        val query = request.agenda
        val parameters =
            buildMap {
                put("scope", query.scope.name.lowercase())
                query.workspaceId?.let { put("workspaceId", it.toString()) }
                query.query?.let { put("query", it) }
                put("pageSize", "50")
                request.collectionVersion?.let { put("collectionVersion", it) }
                request.anchorBoardId?.let { put("anchorBoardId", it.toString()) }
                request.beforeBoardId?.let { put("beforeBoardId", it.toString()) }
                cursor?.let { put("cursor", it) }
            }
        val page = api.agendaBoardsPage(parameters)
        ensureCurrent()
        validatePage(page, 50, cursor, request.collectionVersion)
        require(page.items.all { it.id > 0 && it.workspaceId > 0 })
        require(
            page.items
                .map { it.id }
                .distinct()
                .size == page.items.size,
        )
        require(
            query.scope != com.johnsontech.kanbantasker.core.model.AgendaScope.CURRENT ||
                page.items.all { it.workspaceId == query.workspaceId },
        )
        validateSeek(page, cursor, request.anchorBoardId, request.beforeBoardId) { it.id }
        return CollectionPage(
            page.items.map {
                AgendaBoardOption(it.id, it.workspaceId, it.workspaceName, it.name)
            },
            page.nextCursor,
            page.collectionVersion,
            page.totalCount,
        )
    }

    private suspend fun requireWindows(ensureCurrent: () -> Unit) {
        check(capabilities.supports("agenda-groups", "agenda-standard-windows"))
        ensureCurrent()
    }
}

private const val GROUP_PREVIEW_SIZE = 8

private fun validateTaskScope(
    rows: List<KanbanTask>,
    query: GroupedAgendaQuery,
) {
    require(rows.all { it.id > 0 && it.boardId > 0 && (it.workspaceId ?: 0) > 0 })
    require(
        query.scope != com.johnsontech.kanbantasker.core.model.AgendaScope.CURRENT ||
            rows.all { it.workspaceId == query.workspaceId },
    )
}

private fun GroupedAgendaQuery.isInitialView(cursor: String?): Boolean =
    cursor == null &&
        collectionVersion == null &&
        anchorGroupKey == null &&
        beforeGroupKey == null &&
        anchorTaskId == null &&
        beforeTaskId == null

private fun GroupedAgendaQuery.parameters(cursor: String?): Map<String, String> =
    buildMap {
        put("scope", scope.name.lowercase())
        workspaceId?.let { put("workspaceId", it.toString()) }
        boardId?.let { put("boardId", it.toString()) }
        put("grouping", grouping.wireValue)
        put("timeZoneId", timeZoneId)
        put("asOf", asOf.toString())
        put("query", query)
        put("priority", priority)
        put("includeArchived", includeArchived.toString())
        put("pageSize", pageSize.toString())
        anchorGroupKey?.let { put("anchorGroupKey", it) }
        beforeGroupKey?.let { put("beforeGroupKey", it) }
        anchorTaskId?.let { put("anchorTaskId", it.toString()) }
        beforeTaskId?.let { put("beforeTaskId", it.toString()) }
        collectionVersion?.let { put("collectionVersion", it) }
        cursor?.let { put("cursor", it) }
    }

private fun GroupedAgendaViewWire.toDomain(expectedVersion: String?): GroupedAgendaRead.Paged {
    validate(expectedVersion)
    return GroupedAgendaRead.Paged(
        summary =
            GroupedAgendaSummary(
                summary.totalCount,
                summary.matchingCount,
                summary.openCount,
                summary.overdueCount,
                summary.highCount,
                summary.collectionVersion,
            ),
        groups =
            CollectionPage(
                groups.items.map { AgendaGroupSummary(it.key, it.title, it.totalCount, it.workspaceId, it.boardId) },
                groups.nextCursor,
                groups.collectionVersion,
                groups.totalCount,
            ),
        previews = previews.map { AgendaGroupPreview(it.groupKey, it.tasks.toDomain()) },
    )
}

private fun GroupedAgendaViewWire.validate(expectedVersion: String?) {
    require(summary.collectionVersion.isNotBlank())
    require(expectedVersion == null || summary.collectionVersion == expectedVersion)
    require(expectedVersion != null || groups.totalCount != null)
    require(summary.collectionVersion == groups.collectionVersion && groups.items.size <= GROUP_PREVIEW_SIZE)
    require(listOf(summary.totalCount, summary.matchingCount, summary.openCount, summary.overdueCount, summary.highCount).all { it >= 0 })
    require(
        groups.items
            .map { it.key }
            .distinct()
            .size == groups.items.size,
    )
    require(previews.size == groups.items.size && previews.map { it.groupKey }.toSet() == groups.items.map { it.key }.toSet())
    val totals = groups.items.associate { it.key to it.totalCount }
    previews.forEach { preview ->
        require(preview.tasks.collectionVersion == summary.collectionVersion)
        require(preview.tasks.totalCount == totals[preview.groupKey])
        require(preview.tasks.items.size <= GROUP_PREVIEW_SIZE)
        require(
            preview.tasks.items
                .map { it.id }
                .distinct()
                .size == preview.tasks.items.size,
        )
    }
}

private fun CollectionPageWire<KanbanTask>.toDomain(): CollectionPage<KanbanTask> {
    val display = TagDisplayMapper(tagDisplay)
    return CollectionPage(
        items.map { it.copy(tagDisplay = display.resolve(it.workspaceId, it.tags)) },
        nextCursor,
        collectionVersion,
        totalCount,
    )
}

private fun GroupedAgendaSummaryWire.toDomain() =
    GroupedAgendaSummary(totalCount, matchingCount, openCount, overdueCount, highCount, collectionVersion)

private fun GroupedAgendaSummaryWire.validate(expected: String?) {
    require(collectionVersion.isNotBlank() && (expected == null || expected == collectionVersion))
    require(listOf(totalCount, matchingCount, openCount, overdueCount, highCount).all { it >= 0 })
}

private fun <T> validatePage(
    page: CollectionPageWire<T>,
    limit: Int,
    cursor: String?,
    expected: String?,
) {
    require(limit in 1..50 && page.items.size <= limit && page.collectionVersion.isNotBlank())
    require(expected == null || expected == page.collectionVersion)
    require(cursor != null || page.totalCount != null)
    require(page.totalCount?.let { it >= page.items.size } != false)
    require(page.nextCursor == null || page.nextCursor != cursor)
    require(page.items.isNotEmpty() || page.nextCursor == null)
}

private fun <T, K> validateSeek(
    page: CollectionPageWire<T>,
    cursor: String?,
    anchor: K?,
    before: K?,
    key: (T) -> K,
) {
    require((anchor == null && before == null) || page.isAnchoredWindow)
    require(cursor != null || anchor == null || page.items.firstOrNull()?.let(key) == anchor)
    require(before == null || page.items.none { key(it) == before })
}
