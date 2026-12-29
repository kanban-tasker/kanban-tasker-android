package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupPage
import com.johnsontech.kanbantasker.core.model.ListTagGroupSeek
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListTagGroupPageWire

internal class ListTagPageReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun groups(
        query: ListItemPageQuery,
        cursor: String?,
        seek: ListTagGroupSeek = ListTagGroupSeek(),
    ): ListTagGroupPage {
        val normalized = normalize(query)
        capabilities.supports("list-item-tag-groups")
        val reversible = capabilities.supportsOptional("list-tag-reversible-windows")
        if (seek.before != null || seek.anchor != null) check(reversible) { "Reversible tag windows are not available on this server." }
        require(
            seek.before
                ?.handle
                ?.length
                ?.let { it in 1..4096 } != false,
        )
        require(
            seek.anchor
                ?.handle
                ?.length
                ?.let { it in 1..4096 } != false,
        )
        val response =
            api.listTagGroupsPage(
                normalized.workspaceId,
                normalized.listId,
                normalized.query,
                cursor,
                normalized.includeCompleted,
                beforeGroupHandle = seek.before?.handle,
                anchorGroupHandle = seek.anchor?.handle,
            )
        validate(response, cursor)
        if (reversible) require(response.items.all { it.groupKey != null })
        val groups =
            response.items.map {
                ListTagGroup(
                    ListTagGroupKey.Protected(it.groupHandle, it.groupKey ?: it.groupHandle),
                    it.isUntagged,
                    it.displayValue,
                    it.itemCount,
                )
            }
        return ListTagGroupPage(
            CollectionPage(groups, response.nextCursor, response.collectionVersion, response.totalCount),
            response.listTagGroupCounts?.uniqueItemCount,
            response.listTagGroupCounts?.membershipCount,
        )
    }

    suspend fun items(
        query: ListItemPageQuery,
        group: ListTagGroupKey,
        cursor: String?,
    ): CollectionPage<TaskListItem> {
        val normalized = normalize(query)
        capabilities.supports("list-item-tag-groups")
        if (normalized.anchorItemId != null || normalized.beforeItemId != null) capabilities.supports("list-tag-reversible-windows")
        require(group is ListTagGroupKey.Protected && group.handle.length in 1..4096)
        val response =
            api.listTagGroupItemsPage(
                normalized.workspaceId,
                normalized.listId,
                group.handle,
                normalized.query,
                cursor,
                normalized.includeCompleted,
                anchorItemId = normalized.anchorItemId,
                beforeItemId = normalized.beforeItemId,
            )
        require(response.collectionVersion.isNotBlank() && response.items.size <= LIST_PAGE_SIZE)
        require(response.nextCursor?.isNotBlank() != false)
        if (cursor == null) require(requireNotNull(response.totalCount) >= response.items.size)
        require(response.items.distinctBy { it.id }.size == response.items.size)
        response.items.forEach { validateItem(it, normalized) }
        val display = TagDisplayMapper(response.tagDisplay)
        return CollectionPage(
            response.items.map { it.copy(tagDisplay = display.resolve(normalized.workspaceId, it.tags)) },
            response.nextCursor,
            response.collectionVersion,
            response.totalCount,
        )
    }

    private fun normalize(query: ListItemPageQuery): ListItemPageQuery {
        require(query.workspaceId > 0 && query.listId > 0)
        require(query.order == ListItemPageOrder.MANUAL)
        require(query.anchorItemId?.let { it > 0 } != false && query.beforeItemId?.let { it > 0 } != false)
        require(query.anchorItemId == null || query.beforeItemId == null)
        return query.copy(query = query.query.trim()).also { require(it.query.length <= MAX_LIST_QUERY_LENGTH) }
    }

    private fun validate(
        response: ListTagGroupPageWire,
        cursor: String?,
    ) {
        require(response.collectionVersion.isNotBlank() && response.items.size <= LIST_PAGE_SIZE)
        require(response.nextCursor?.isNotBlank() != false)
        require(response.items.distinctBy { it.groupKey ?: it.groupHandle }.size == response.items.size)
        response.items.forEach {
            require(it.groupHandle.length in 1..4096 && it.groupHandle.isNotBlank())
            require(it.groupKey?.matches(Regex("[A-Fa-f0-9]{64}")) != false)
            require(it.itemCount > 0)
        }
        if (cursor != null) return
        val counts = requireNotNull(response.listTagGroupCounts)
        require(requireNotNull(response.totalCount) >= response.items.size && counts.groupCount == response.totalCount)
        require(counts.uniqueItemCount >= 0 && counts.membershipCount >= counts.uniqueItemCount)
        require(counts.membershipCount >= counts.groupCount)
    }
}

internal fun validateItem(
    item: TaskListItem,
    query: ListItemPageQuery,
) {
    require(item.id > 0 && item.listId == query.listId)
    require(item.workspaceId == null || item.workspaceId == query.workspaceId)
    require(item.archivedAt == null && (query.includeCompleted || !item.isCompleted))
}
