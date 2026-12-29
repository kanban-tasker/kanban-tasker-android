package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceArchiveFilter
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogQuery
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.WorkspacePageWire

internal class WorkspaceCatalogReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun metadata(workspaceId: Int): Workspace {
        require(workspaceId > 0)
        return api.workspace(workspaceId).also {
            require(it.id == workspaceId) { "The workspace details do not match the requested workspace." }
        }
    }

    suspend fun page(
        query: String,
        archive: WorkspaceArchiveFilter,
        cursor: String?,
        anchorWorkspaceId: Int? = null,
        beforeWorkspaceId: Int? = null,
    ): WorkspaceCatalogPage {
        val normalized = query.trim()
        require(normalized.length <= MAX_QUERY_LENGTH) { "Workspace search is too long." }
        require(anchorWorkspaceId == null || anchorWorkspaceId > 0)
        require(beforeWorkspaceId == null || beforeWorkspaceId > 0)
        require(anchorWorkspaceId == null || beforeWorkspaceId == null)
        if (beforeWorkspaceId != null) {
            capabilities.supports("workspaces", "workspace-before-anchors")
        } else if (anchorWorkspaceId == null) {
            capabilities.supports("workspaces")
        } else {
            capabilities.supports("workspaces", "workspace-anchors")
        }
        val response =
            api.workspacesPage(
                WorkspaceCatalogQuery(normalized, archive, cursor, anchorWorkspaceId, beforeWorkspaceId).parameters(),
            )
        validate(response, cursor)
        require(response.isAnchoredWindow == (anchorWorkspaceId != null || beforeWorkspaceId != null)) {
            "The workspace anchor was not preserved."
        }
        return WorkspaceCatalogPage(
            CollectionPage(response.items, response.nextCursor, response.collectionVersion, response.totalCount),
            response.counts?.activeCount,
            response.counts?.archivedCount,
            response.isAnchoredWindow,
        )
    }

    private fun validate(
        page: WorkspacePageWire,
        cursor: String?,
    ) {
        require(page.collectionVersion.isNotBlank())
        require(page.items.size <= PAGE_SIZE && page.items.all { it.id > 0 })
        require(page.nextCursor?.isNotBlank() != false)
        if (cursor != null) return
        require(requireNotNull(page.totalCount) >= page.items.size)
        val counts = requireNotNull(page.counts) { "The complete workspace counts are unavailable." }
        require(counts.activeCount >= 0 && counts.archivedCount >= 0)
    }
}

private fun WorkspaceCatalogQuery.parameters(): Map<String, String> =
    buildMap {
        put("query", query)
        put("archive", archive.wireValue)
        put("pageSize", PAGE_SIZE.toString())
        cursor?.let { put("cursor", it) }
        anchorWorkspaceId?.let { put("anchorWorkspaceId", it.toString()) }
        beforeWorkspaceId?.let { put("beforeWorkspaceId", it.toString()) }
    }

private const val MAX_QUERY_LENGTH = 500
private const val PAGE_SIZE = 50
