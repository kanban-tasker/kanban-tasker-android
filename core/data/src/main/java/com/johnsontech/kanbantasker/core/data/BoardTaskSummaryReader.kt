package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskStepPreview
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.network.BoardTaskSummaryWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class BoardTaskSummaryReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)
    private val preparation = Mutex()
    private var prepared = false

    suspend fun page(
        workspaceId: Int,
        query: BoardTaskPageQuery,
        ensureCurrent: () -> Unit,
    ): BoardTaskSummaryPage {
        validateQuery(workspaceId, query)
        prepare(ensureCurrent)
        val response = api.boardTaskSummaryPage(workspaceId, query.parameters())
        ensureCurrent()
        validatePage(response, query)
        validateWindowIdentities(response, query)
        val display = TagDisplayMapper(response.tagDisplay)
        return BoardTaskSummaryPage(
            CollectionPage(
                response.items.map { mapSummary(it).copy(tagDisplay = display.resolve(workspaceId, it.tags)) },
                response.nextCursor,
                response.collectionVersion,
                response.totalCount,
            ),
            response.isAnchoredWindow,
        )
    }

    private suspend fun prepare(ensureCurrent: () -> Unit) =
        preparation.withLock {
            if (!prepared) capabilities.supports("tasks", "task-effective-columns", "task-before-anchors")
            ensureCurrent()
            prepared = true
        }

    private fun validateQuery(
        workspaceId: Int,
        query: BoardTaskPageQuery,
    ) {
        require(workspaceId > 0 && query.boardId > 0 && query.effectiveColumnId > 0)
        require(query.query.trim().length <= MAX_QUERY_LENGTH)
        require(query.archive in setOf("active", "archived", "all"))
        require(query.sort in setOf("manual", "priority", "due-date", "title"))
        require(query.timeZoneId.isNotBlank())
        val cursor = query.cursor
        require(cursor == null || (cursor.isNotBlank() && cursor.length <= MAX_CURSOR_LENGTH))
        validateAnchors(query)
    }

    private fun validateAnchors(query: BoardTaskPageQuery) {
        val anchor = query.anchorTaskId
        val before = query.beforeTaskId
        require(anchor == null || anchor > 0)
        require(before == null || before > 0)
        require(query.anchorTaskId == null || query.beforeTaskId == null)
    }

    private fun validatePage(
        response: CollectionPageWire<BoardTaskSummaryWire>,
        query: BoardTaskPageQuery,
    ) {
        require(response.collectionVersion.isNotBlank() && response.collectionVersion != "legacy")
        require(response.items.size <= PAGE_SIZE)
        require(response.nextCursor?.isNotBlank() != false && response.nextCursor != query.cursor.orEmpty())
        require(response.isAnchoredWindow == (query.anchorTaskId != null || query.beforeTaskId != null))
        if (query.cursor == null) require(requireNotNull(response.totalCount) >= response.items.size)
        response.totalCount?.let { require(it >= response.items.size) }
        response.items.forEach { validateSummary(it, query) }
    }

    private fun validateWindowIdentities(
        response: CollectionPageWire<BoardTaskSummaryWire>,
        query: BoardTaskPageQuery,
    ) {
        require(
            response.items
                .map { it.id }
                .toSet()
                .size == response.items.size,
        )
        if (query.anchorTaskId != null && query.cursor == null) require(response.items.firstOrNull()?.id == query.anchorTaskId)
        require(query.beforeTaskId == null || response.items.none { it.id == query.beforeTaskId })
    }

    private fun validateSummary(
        item: BoardTaskSummaryWire,
        query: BoardTaskPageQuery,
    ) {
        require(item.id > 0 && item.boardId == query.boardId)
        require(query.archive == "all" || item.isArchived == (query.archive == "archived"))
        require(item.descriptionPreview.length <= MAX_PREVIEW_LENGTH)
        require(item.stepCount >= 0 && item.completedStepCount in 0..item.stepCount && item.attachmentCount >= 0)
        require(item.stepPreview.size <= MAX_STEP_PREVIEWS && item.stepPreview.size <= item.stepCount)
        require(
            item.stepPreview.all { it.id > 0 } &&
                item.stepPreview
                    .map { it.id }
                    .toSet()
                    .size == item.stepPreview.size,
        )
    }
}

private fun BoardTaskPageQuery.parameters(): Map<String, String> =
    buildMap {
        put("boardId", boardId.toString())
        put("effectiveColumnId", effectiveColumnId.toString())
        put("query", query.trim())
        put("archive", archive)
        put("sort", sort)
        put("timeZoneId", timeZoneId)
        put("pageSize", PAGE_SIZE.toString())
        put("includeMetadata", "false")
        cursor?.let { put("cursor", it) }
        anchorTaskId?.let { put("anchorTaskId", it.toString()) }
        beforeTaskId?.let { put("beforeTaskId", it.toString()) }
    }

private fun mapSummary(row: BoardTaskSummaryWire) =
    BoardTaskSummary(
        row.id,
        row.boardId,
        row.title,
        row.descriptionPreview,
        row.category,
        row.positionKey,
        row.colorKey,
        row.tags,
        row.isArchived,
        row.isTitleCollapsed,
        row.startAt,
        row.dueAt,
        row.endAt,
        row.finishedAt,
        row.stepCount,
        row.completedStepCount,
        row.attachmentCount,
        row.recurrenceKind,
        row.stepPreview.map { BoardTaskStepPreview(it.id, it.title, it.isComplete, it.position) },
    )

private const val PAGE_SIZE = 50
private const val MAX_QUERY_LENGTH = 500
private const val MAX_CURSOR_LENGTH = 4096
private const val MAX_PREVIEW_LENGTH = 256
private const val MAX_STEP_PREVIEWS = 3
