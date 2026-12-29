package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal suspend fun KanbanApiService.readBoardMetadataCatalog(
    workspaceId: Int,
    ensureCurrent: () -> Unit,
): List<Board> {
    require(workspaceId > 0)
    val rows =
        readCompleteCollection(ensureCurrent) { cursor ->
            val page = boardCatalogPage(workspaceId, "", cursor, "all", 100, includeMetadata = true)
            require(!page.isAnchoredWindow)
            CollectionPageWire(page.items, page.nextCursor, page.collectionVersion, page.totalCount)
        }
    require(rows.map { it.id }.toSet().size == rows.size) { "Board metadata contains duplicate identities." }
    return rows.map { item ->
        val full = requireNotNull(item.metadata) { "Complete board metadata is missing." }
        requireNotNull(full.notes) { "Complete editable board notes are missing." }
        require(
            item.id > 0 &&
                item.id == full.id &&
                item.workspaceId == workspaceId &&
                full.workspaceId == workspaceId &&
                item.name == full.name &&
                item.createdAt == full.createdAt &&
                item.archivedAt == full.archivedAt,
        ) {
            "Complete board metadata does not match its collection item."
        }
        full
    }
}
