package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ListCardPageQuery
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListCatalogWire

internal class ListCardPageReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun page(
        query: ListCardPageQuery,
        cursor: String?,
    ): ListCatalogPage {
        val normalized = query.copy(query = query.query.trim())
        require(normalized.workspaceId > 0 && normalized.query.length <= MAX_LIST_QUERY_LENGTH)
        require(normalized.anchorListId?.let { it > 0 } != false)
        require(normalized.beforeListId?.let { it > 0 } != false)
        require(normalized.anchorListId == null || normalized.beforeListId == null)
        require(capabilities.supportsOptional("list-cards")) { "The required list card collection contract is unavailable." }
        if (normalized.beforeListId != null) capabilities.supports("list-card-before-anchors")
        val response =
            api.listCardsPage(
                normalized.workspaceId,
                normalized.query,
                cursor,
                normalized.includeCompleted,
                normalized.order.wireValue,
                anchorListId = normalized.anchorListId,
                beforeListId = normalized.beforeListId,
            )
        require(response.isAnchoredWindow == (normalized.anchorListId != null || normalized.beforeListId != null)) {
            "The list seek was not preserved."
        }
        return map(response, normalized.workspaceId, cursor)
    }

    private fun map(
        response: ListCatalogWire,
        workspaceId: Int,
        cursor: String?,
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
            require(requireNotNull(response.listCardCounts).matchedItemCount >= 0)
        }
        val items =
            response.items.map {
                require(it.id > 0 && it.workspaceId == workspaceId && it.archivedAt == null)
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
                )
            }
        return ListCatalogPage(
            CollectionPage(items, response.nextCursor, response.collectionVersion, response.totalCount),
            isAnchoredWindow = response.isAnchoredWindow,
            matchedItemCount = response.listCardCounts?.matchedItemCount,
        )
    }
}
