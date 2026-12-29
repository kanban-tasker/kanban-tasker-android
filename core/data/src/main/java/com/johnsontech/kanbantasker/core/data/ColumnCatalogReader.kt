package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPageQuery
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelection
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelectionQuery
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.ColumnCatalogWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class ColumnCatalogReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun window(
        workspaceId: Int,
        boardId: Int,
        query: ConfiguredColumnPageQuery,
    ): ConfiguredColumnPage {
        validateSeek(workspaceId, boardId, query)
        check(capabilities.supports("configured-columns", "configured-column-details", "configured-column-anchors"))
        val page =
            api.configuredColumnsPage(
                workspaceId,
                boardId,
                query.query.trim(),
                query.cursor,
                PAGE_SIZE,
                query.anchorColumnId,
                query.beforeColumnId,
            )
        validateWindow(page, query)
        val items = page.items.map { fullColumn(it, boardId) }
        require(items.distinctBy { it.id }.size == items.size)
        require(
            items.zipWithNext().all { (left, right) ->
                left.position < right.position ||
                    left.position == right.position &&
                    left.id < right.id
            },
        )
        validateWitness(page, query, items)
        return ConfiguredColumnPage(CollectionPage(items, page.nextCursor, page.collectionVersion, page.totalCount), page.isAnchoredWindow)
    }

    private fun validateWindow(
        page: CollectionPageWire<ColumnCatalogWire>,
        query: ConfiguredColumnPageQuery,
    ) {
        require(page.collectionVersion.isNotBlank() && page.items.size <= PAGE_SIZE)
        val nextCursor = page.nextCursor
        require(nextCursor == null || (nextCursor.isNotBlank() && nextCursor != query.cursor))
        require(page.items.isNotEmpty() || page.nextCursor == null)
        if (query.cursor == null) require(requireNotNull(page.totalCount) >= page.items.size)
    }

    private fun validateWitness(
        page: CollectionPageWire<ColumnCatalogWire>,
        query: ConfiguredColumnPageQuery,
        items: List<KanbanColumn>,
    ) {
        require(page.isAnchoredWindow == (query.anchorColumnId != null || query.beforeColumnId != null))
        if (query.cursor == null && query.anchorColumnId != null) require(items.firstOrNull()?.id == query.anchorColumnId)
        if (query.beforeColumnId != null) require(items.none { it.id == query.beforeColumnId })
    }

    private fun validateSeek(
        workspaceId: Int,
        boardId: Int,
        query: ConfiguredColumnPageQuery,
    ) {
        require(workspaceId > 0 && boardId > 0 && query.query.length <= MAX_QUERY_LENGTH)
        require((query.anchorColumnId ?: 1) > 0 && (query.beforeColumnId ?: 1) > 0)
        require(query.anchorColumnId == null || query.beforeColumnId == null)
        require(query.cursor?.isNotBlank() != false)
    }

    suspend fun selection(
        workspaceId: Int,
        boardId: Int,
        query: ConfiguredColumnSelectionQuery,
    ): ConfiguredColumnSelection {
        validateSelection(workspaceId, boardId, query)
        check(capabilities.supports("configured-columns", "configured-column-details", "configured-column-by-id"))
        val response =
            if (query.columnId != null) {
                api.configuredColumnDetail(workspaceId, boardId, requireNotNull(query.columnId))
            } else {
                api.configuredColumnNamed(workspaceId, boardId, query.name)
            }
        val version = requireNotNull(response.collectionVersion)
        require(version.isNotBlank() && version != "legacy")
        val default = requireNotNull(response.defaultCategory)
        require(default.length <= MAX_QUERY_LENGTH)
        val selected = response.selected?.let { fullColumn(it, boardId) }
        val first = response.firstConfiguredColumn?.let { fullColumn(it, boardId) }
        if (query.columnId != null) require(selected?.id == query.columnId)
        return ConfiguredColumnSelection(selected, default, first, version)
    }

    private fun validateSelection(
        workspaceId: Int,
        boardId: Int,
        query: ConfiguredColumnSelectionQuery,
    ) {
        require(workspaceId > 0 && boardId > 0)
        require(query.name?.length?.let { it <= MAX_QUERY_LENGTH } != false)
        require((query.columnId ?: 1) > 0 && (query.columnId == null || query.name == null))
    }

    suspend fun page(
        workspaceId: Int,
        boardId: Int,
        query: String,
        cursor: String?,
    ): CollectionPage<KanbanColumn> {
        require(workspaceId > 0 && boardId > 0)
        val normalized = query.trim()
        require(normalized.length <= MAX_QUERY_LENGTH)
        supportsPaging()
        val page = api.configuredColumnsPage(workspaceId, boardId, normalized, cursor)
        require(page.collectionVersion.isNotBlank() && page.items.size <= PAGE_SIZE)
        require(page.nextCursor?.isNotBlank() != false)
        if (cursor == null) require(requireNotNull(page.totalCount) >= page.items.size)
        val items = page.items.map { fullColumn(it, boardId) }
        require(items.map { it.id }.distinct().size == items.size)
        return CollectionPage(items, page.nextCursor, page.collectionVersion, page.totalCount)
    }

    suspend fun detail(
        workspaceId: Int,
        boardId: Int,
        columnId: Int,
    ): KanbanColumn {
        require(workspaceId > 0 && boardId > 0 && columnId > 0)
        supportsPaging()
        val column = fullColumn(requireNotNull(api.configuredColumnDetail(workspaceId, boardId, columnId).selected), boardId)
        require(column.id == columnId && column.boardId == boardId)
        return column
    }

    private suspend fun supportsPaging() = capabilities.supports("configured-columns", "configured-column-details")

    suspend fun named(
        workspaceId: Int,
        boardId: Int,
        name: String,
    ): KanbanColumn? {
        require(workspaceId > 0 && boardId > 0 && name.isNotBlank() && name.length <= MAX_QUERY_LENGTH)
        supportsPaging()
        return api.configuredColumnNamed(workspaceId, boardId, name).selected?.let { fullColumn(it, boardId) }
    }

    private fun fullColumn(
        item: ColumnCatalogWire,
        boardId: Int,
    ): KanbanColumn {
        val full = requireNotNull(item.details) { "Complete column details are unavailable." }
        require(item.id > 0 && item.id == full.id && item.boardId == boardId && full.boardId == boardId)
        require(item.name == full.columnName && item.position == full.position)
        return full
    }
}

private const val PAGE_SIZE = 50
private const val MAX_QUERY_LENGTH = 500
