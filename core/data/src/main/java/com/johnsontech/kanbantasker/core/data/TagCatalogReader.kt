package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.TagCatalogPage
import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class TagCatalogReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun page(
        workspaceId: Int,
        query: TagCatalogQuery,
    ): TagCatalogPage {
        validateQuery(workspaceId, query)
        check(capabilities.supports("tags", "tag-catalog-anchors"))
        val page =
            api.tagCatalogPage(
                workspaceId,
                query.query.trim(),
                query.cursor,
                query.anchorTagId,
                query.beforeTagId,
            )
        validatePage(workspaceId, query, page)
        validateSeek(query, page)
        return TagCatalogPage(CollectionPage(page.items, page.nextCursor, page.collectionVersion, page.totalCount), page.isAnchoredWindow)
    }

    private fun validateQuery(
        workspaceId: Int,
        query: TagCatalogQuery,
    ) {
        require(workspaceId > 0 && query.query.length <= 500)
        require((query.anchorTagId ?: 1) > 0)
        require((query.beforeTagId ?: 1) > 0)
        require(query.anchorTagId == null || query.beforeTagId == null)
        require(query.cursor == null || (query.anchorTagId == null && query.beforeTagId == null))
    }

    private fun validatePage(
        workspaceId: Int,
        query: TagCatalogQuery,
        page: CollectionPageWire<TaskTag>,
    ) {
        require(page.collectionVersion.isNotBlank() && page.items.size <= 50)
        validateCursor(query, page)
        require(page.items.all { it.id > 0 && it.workspaceId == workspaceId })
        require(page.items.distinctBy { it.id }.size == page.items.size)
        if (query.cursor == null) require(requireNotNull(page.totalCount) >= page.items.size)
    }

    private fun validateCursor(
        query: TagCatalogQuery,
        page: CollectionPageWire<TaskTag>,
    ) {
        val next = page.nextCursor
        require(next == null || (next.isNotBlank() && next != query.cursor))
        require(page.items.isNotEmpty() || next == null)
    }

    private fun validateSeek(
        query: TagCatalogQuery,
        page: CollectionPageWire<TaskTag>,
    ) {
        if (query.anchorTagId != null) require(page.isAnchoredWindow && page.items.firstOrNull()?.id == query.anchorTagId)
        if (query.beforeTagId != null) require(page.isAnchoredWindow && page.items.none { it.id == query.beforeTagId })
    }
}
