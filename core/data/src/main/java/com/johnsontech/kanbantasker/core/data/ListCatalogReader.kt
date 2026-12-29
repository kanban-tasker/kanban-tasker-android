package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListCatalogWire

internal class ListCatalogReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun page(
        workspaceId: Int,
        query: String,
        cursor: String?,
        anchorListId: Int?,
        includeArchived: Boolean = false,
    ): ListCatalogPage {
        require(workspaceId > 0)
        require(anchorListId == null || anchorListId > 0)
        val normalized = query.trim()
        require(normalized.length <= MAX_LIST_QUERY_LENGTH)
        val supported = if (anchorListId == null) capabilities.supports("lists") else capabilities.supports("lists", "list-anchors")
        require(supported) { "The required list collection contract is unavailable." }
        val response =
            api.listCatalogPage(
                workspaceId,
                normalized,
                cursor,
                anchorListId = anchorListId,
                archive = if (includeArchived) "all" else "active",
            )
        require(response.isAnchoredWindow == (anchorListId != null)) { "The list anchor was not preserved." }
        return map(response, workspaceId, cursor, includeArchived)
    }

    suspend fun metadata(
        workspaceId: Int,
        listId: Int,
    ): TaskList {
        require(workspaceId > 0 && listId > 0)
        require(capabilities.supports("lists")) { "The required list collection contract is unavailable." }
        val value = api.listMetadata(workspaceId, listId)
        require(value.id == listId && value.workspaceId == workspaceId)
        return value.copy(items = emptyList())
    }

    private fun map(
        response: ListCatalogWire,
        workspaceId: Int,
        cursor: String?,
        includeArchived: Boolean,
    ): ListCatalogPage {
        require(response.collectionVersion.isNotBlank() && response.items.size <= LIST_PAGE_SIZE)
        require(response.nextCursor?.isNotBlank() != false)
        require(
            response.items
                .map { it.id }
                .distinct()
                .size == response.items.size,
        )
        if (cursor == null) {
            require(requireNotNull(response.totalCount) >= response.items.size)
            val counts = requireNotNull(response.counts)
            require(counts.activeCount >= 0 && counts.archivedCount >= 0)
        }
        val items =
            response.items.map {
                require(it.id > 0 && it.workspaceId == workspaceId)
                require(includeArchived || it.archivedAt == null)
                require(it.itemCount >= 0 && it.completedItemCount in 0..it.itemCount)
                ListCatalogItem(
                    it.id,
                    workspaceId,
                    it.name,
                    it.notesPreview,
                    it.colorHex,
                    it.iconKey,
                    it.sortOrder,
                    it.itemCount,
                    it.completedItemCount,
                    it.archivedAt,
                )
            }
        return ListCatalogPage(
            CollectionPage(items, response.nextCursor, response.collectionVersion, response.totalCount),
            response.counts?.activeCount,
            response.counts?.archivedCount,
            response.isAnchoredWindow,
        )
    }
}

internal const val MAX_LIST_QUERY_LENGTH = 500
internal const val LIST_PAGE_SIZE = 50
