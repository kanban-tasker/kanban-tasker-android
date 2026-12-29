package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceArchiveFilter
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import retrofit2.HttpException

/** Exact current context, or the existing server-ordered first active choice. */
internal class WorkspaceContextReader(
    api: KanbanApiService,
) {
    private val catalog = WorkspaceCatalogReader(api)

    suspend fun read(
        selectedId: Int?,
        onSelectedMissing: () -> Unit = {},
    ): Workspace? {
        val selected = selectedId?.let { retained(it, onSelectedMissing) }
        if (selected != null && selected.archivedAt == null) return selected
        val page = catalog.page("", WorkspaceArchiveFilter.ACTIVE, null)
        require(page.page.items.all { it.archivedAt == null })
        require(page.page.items.isNotEmpty() || (page.page.totalCount == 0 && page.page.nextCursor == null)) {
            "An incomplete workspace page cannot establish an empty account."
        }
        return page.page.items.firstOrNull()
    }

    private suspend fun retained(
        id: Int,
        onSelectedMissing: () -> Unit,
    ): Workspace? =
        try {
            catalog.metadata(id)
        } catch (error: HttpException) {
            if (error.code() != 404) throw error
            onSelectedMissing()
            null
        }
}
