package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardColumnSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.network.BoardColumnSummaryPageWire
import com.johnsontech.kanbantasker.core.network.BoardColumnSummaryWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class BoardColumnSummaryReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)
    private val preparation = Mutex()
    private var prepared = false

    suspend fun page(
        workspaceId: Int,
        boardId: Int,
        query: BoardColumnPageQuery,
        ensureCurrent: () -> Unit,
    ): BoardColumnSummaryPage {
        validateQuery(workspaceId, boardId, query)
        prepare(ensureCurrent)
        val response = api.boardColumnSummaryPage(workspaceId, boardId, query.parameters())
        ensureCurrent()
        validatePage(response, query)
        response.items.forEach { validateColumn(it, boardId) }
        val items = response.items.map(::mapColumn)
        return BoardColumnSummaryPage(
            CollectionPage(items, response.nextCursor, response.collectionVersion, response.totalCount),
            response.boardColumnCounts?.matchedTaskCount,
            response.isAnchoredWindow,
        )
    }

    private suspend fun prepare(ensureCurrent: () -> Unit) =
        preparation.withLock {
            if (!prepared) {
                capabilities.supports(
                    "effective-board-columns",
                    "effective-column-before-anchors",
                    "task-effective-columns",
                    "task-effective-column-move",
                )
            }
            ensureCurrent()
            prepared = true
        }

    private fun validateQuery(
        workspaceId: Int,
        boardId: Int,
        query: BoardColumnPageQuery,
    ) {
        require(workspaceId > 0 && boardId > 0)
        require(query.query.trim().length <= MAX_QUERY_LENGTH)
        require(query.archive in setOf("active", "archived", "all"))
        require(query.sort in setOf("manual", "priority", "due-date", "title"))
        require(query.timeZoneId.isNotBlank())
        val cursor = query.cursor
        require(cursor == null || (cursor.isNotBlank() && cursor.length <= MAX_CURSOR_LENGTH))
        validateAnchors(query)
    }

    private fun validateAnchors(query: BoardColumnPageQuery) {
        val anchor = query.anchorColumnId
        val before = query.beforeColumnId
        require(anchor == null || anchor > 0)
        require(before == null || before > 0)
        require(anchor == null || before == null)
    }

    private fun validatePage(
        response: BoardColumnSummaryPageWire,
        query: BoardColumnPageQuery,
    ) {
        require(response.collectionVersion.isNotBlank() && response.collectionVersion != "legacy")
        require(
            response.items.size <= PAGE_SIZE &&
                response.items
                    .map { it.id }
                    .distinct()
                    .size == response.items.size,
        )
        require(response.nextCursor?.isNotBlank() != false && response.nextCursor != query.cursor.orEmpty())
        require(response.isAnchoredWindow == (query.anchorColumnId != null || query.beforeColumnId != null))
        if (query.cursor == null) {
            require(requireNotNull(response.totalCount) >= response.items.size)
            requireNotNull(response.boardColumnCounts)
        }
        response.totalCount?.let { require(it >= response.items.size) }
        validateCountsAndAnchor(response, query)
    }

    private fun validateCountsAndAnchor(
        response: BoardColumnSummaryPageWire,
        query: BoardColumnPageQuery,
    ) {
        response.boardColumnCounts?.let { counts ->
            require(counts.matchedTaskCount >= 0)
            var remaining = counts.matchedTaskCount
            response.items.forEach { item ->
                require(item.taskCount in 0..remaining)
                remaining -= item.taskCount
            }
        }
        if (query.cursor == null && query.anchorColumnId != null) require(response.items.firstOrNull()?.id == query.anchorColumnId)
        require(query.beforeColumnId == null || response.items.none { it.id == query.beforeColumnId })
        require(
            response.items
                .map { it.defaultCategory }
                .distinct()
                .size <= 1,
        )
    }

    private fun validateColumn(
        item: BoardColumnSummaryWire,
        boardId: Int,
    ) {
        require(item.id > 0 && item.boardId == boardId)
        require(item.groupKey.isEmpty() && item.defaultCategory != null)
        require(item.taskCount >= 0 && item.maxTaskLimit >= 0)
        require(item.width.isFinite() && item.width > 0)
    }
}

private fun BoardColumnPageQuery.parameters(): Map<String, String> =
    buildMap {
        put("query", query.trim())
        put("archive", archive)
        put("sort", sort)
        put("timeZoneId", timeZoneId)
        put("pageSize", PAGE_SIZE.toString())
        cursor?.let { put("cursor", it) }
        anchorColumnId?.let { put("anchorColumnId", it.toString()) }
        beforeColumnId?.let { put("beforeColumnId", it.toString()) }
    }

private fun mapColumn(row: BoardColumnSummaryWire) =
    BoardColumnSummary(
        KanbanColumn(
            row.id,
            row.boardId,
            row.name,
            row.position,
            row.maxTaskLimit,
            row.width,
            row.colorHex,
            row.isArchive,
            row.isCompleted,
            row.isFuture,
        ),
        row.taskCount,
        requireNotNull(row.defaultCategory),
    )

private const val PAGE_SIZE = 50
private const val MAX_QUERY_LENGTH = 500
private const val MAX_CURSOR_LENGTH = 4096
