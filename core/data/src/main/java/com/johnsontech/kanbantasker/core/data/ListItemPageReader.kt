package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListItemPage
import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListItemPageWire

internal class ListItemPageReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun page(
        query: ListItemPageQuery,
        cursor: String?,
    ): ListItemPage {
        val normalized = query.copy(query = query.query.trim())
        require(normalized.workspaceId > 0 && normalized.listId > 0)
        require(normalized.query.length <= MAX_LIST_QUERY_LENGTH)
        require(normalized.anchorItemId?.let { it > 0 } != false)
        require(normalized.beforeItemId?.let { it > 0 } != false)
        require(normalized.anchorItemId == null || normalized.beforeItemId == null)
        requireContract(normalized)
        val response =
            api.listItemPage(
                normalized.workspaceId,
                normalized.listId,
                normalized.query,
                cursor,
                normalized.includeCompleted,
                normalized.order.wireValue,
                if (normalized.query.isEmpty()) "All" else "TitleAndTags",
                anchorItemId = normalized.anchorItemId,
                beforeItemId = normalized.beforeItemId,
            )
        require(response.isAnchoredWindow == (normalized.anchorItemId != null || normalized.beforeItemId != null)) {
            "The item seek was not preserved."
        }
        return map(response, normalized, cursor)
    }

    suspend fun detail(
        workspaceId: Int,
        listId: Int,
        itemId: Int,
    ): TaskListItem {
        require(workspaceId > 0 && listId > 0 && itemId > 0)
        val item = api.listItemDetail(workspaceId, listId, itemId)
        require(item.id == itemId && item.listId == listId)
        require(item.workspaceId == null || item.workspaceId == workspaceId)
        return item
    }

    private suspend fun requireContract(query: ListItemPageQuery) {
        val contracts = mutableListOf("list-items")
        if (query.anchorItemId != null) contracts.add("list-item-anchors")
        if (query.beforeItemId != null) contracts.add("list-item-before-anchors")
        if (query.order == ListItemPageOrder.DUE) contracts.add("list-item-due-order")
        if (query.query.isNotEmpty()) contracts.add("list-item-title-tags-search")
        capabilities.supports(contracts)
    }

    private fun map(
        response: ListItemPageWire,
        query: ListItemPageQuery,
        cursor: String?,
    ): ListItemPage {
        require(response.collectionVersion.isNotBlank() && response.items.size <= LIST_PAGE_SIZE)
        require(response.nextCursor?.isNotBlank() != false)
        require(
            response.items
                .map { it.id }
                .distinct()
                .size == response.items.size,
        )
        if (cursor == null) validateCounts(response)
        response.items.forEach { item ->
            require(item.id > 0 && item.listId == query.listId && item.archivedAt == null)
            require(item.workspaceId == null || item.workspaceId == query.workspaceId)
            require(query.includeCompleted || !item.isCompleted)
        }
        val display = TagDisplayMapper(response.tagDisplay)
        return ListItemPage(
            CollectionPage(
                response.items.map { it.copy(tagDisplay = display.resolve(query.workspaceId, it.tags)) },
                response.nextCursor,
                response.collectionVersion,
                response.totalCount,
            ),
            response.itemCounts?.openCount,
            response.itemCounts?.completedCount,
            response.isAnchoredWindow,
        )
    }

    private fun validateCounts(response: ListItemPageWire) {
        val total = requireNotNull(response.totalCount)
        val counts = requireNotNull(response.itemCounts)
        require(total >= response.items.size && counts.openCount >= 0 && counts.completedCount >= 0)
        require(counts.openCount.toLong() + counts.completedCount == total.toLong())
    }
}
