package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal suspend fun KanbanApiService.readWorkspaceCatalog(
    includeArchived: Boolean,
    ensureCurrent: () -> Unit = {},
): List<Workspace> {
    val values = mutableListOf<Workspace>()
    val seen = mutableSetOf<String>()
    var cursor: String? = null
    var version: String? = null
    do {
        currentCoroutineContext().ensureActive()
        ensureCurrent()
        val page = workspaces(includeArchived, cursor)
        ensureCurrent()
        require(page.collectionVersion.isNotBlank() && page.items.size <= CATALOG_PAGE_SIZE)
        require(version == null || version == page.collectionVersion) { "The workspace collection changed during loading." }
        version = page.collectionVersion
        values.addAll(page.items)
        cursor = page.nextCursor
        require(cursor == null || (cursor.isNotBlank() && seen.add(cursor))) { "The workspace continuation did not advance." }
    } while (cursor != null)
    currentCoroutineContext().ensureActive()
    ensureCurrent()
    return values
}

private const val CATALOG_PAGE_SIZE = 100
