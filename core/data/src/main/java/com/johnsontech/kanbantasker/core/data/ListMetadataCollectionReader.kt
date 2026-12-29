package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListSummaryWire

internal suspend fun KanbanApiService.readListMetadataCatalog(
    workspaceId: Int,
    ensureCurrent: () -> Unit,
): List<TaskList> {
    require(workspaceId > 0)
    val rows =
        readCompleteCollection(ensureCurrent) { cursor ->
            val page = listCatalogPage(workspaceId, "", cursor, 100, archive = "all", includeMetadata = true)
            require(!page.isAnchoredWindow)
            CollectionPageWire(page.items, page.nextCursor, page.collectionVersion, page.totalCount)
        }
    require(rows.map { it.id }.toSet().size == rows.size) { "List metadata contains duplicate identities." }
    return rows.map { item ->
        val full = requireNotNull(item.metadata) { "Complete list metadata is missing." }
        requireNotNull(full.notes) { "Complete editable list notes are missing." }
        requireMatchingListIdentity(item, full, workspaceId)
        require(
            item.colorHex == full.colorHex &&
                item.iconKey == full.iconKey &&
                item.sortOrder == full.sortOrder &&
                item.createdAt == full.createdAt &&
                item.updatedAt == full.updatedAt &&
                item.archivedAt == full.archivedAt,
        ) { "Complete list metadata does not match its collection item." }
        full
    }
}

private fun requireMatchingListIdentity(
    item: ListSummaryWire,
    full: TaskList,
    workspaceId: Int,
) {
    require(
        item.id > 0 &&
            item.id == full.id &&
            item.workspaceId == workspaceId &&
            full.workspaceId == workspaceId &&
            item.name == full.name,
    ) { "Complete list metadata does not match its collection identity." }
}
