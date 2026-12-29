package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.network.BoardCatalogWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class BoardCatalogReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun page(
        workspaceId: Int,
        query: String,
        cursor: String?,
        includeArchived: Boolean = true,
        anchorBoardId: Int? = null,
    ): BoardCatalogPage = seekPage(workspaceId, query, cursor, includeArchived, BoardCatalogSeek(anchorBoardId = anchorBoardId))

    suspend fun seekPage(
        workspaceId: Int,
        query: String,
        cursor: String?,
        includeArchived: Boolean,
        seek: BoardCatalogSeek,
    ): BoardCatalogPage {
        require(workspaceId > 0)
        val normalized = query.trim()
        require(normalized.length <= MAX_QUERY_LENGTH) { "Board search is too long." }
        require(supports(seek)) { "This server does not support the required board collection contract." }
        val response =
            api.boardCatalogPage(
                workspaceId,
                normalized,
                cursor,
                if (includeArchived) "all" else "active",
                anchorBoardId = seek.anchorBoardId,
                beforeBoardId = seek.beforeBoardId,
            )
        validateSeek(response, cursor, seek)
        return mapPage(response, workspaceId, includeArchived, cursor)
    }

    private suspend fun supports(seek: BoardCatalogSeek) =
        when {
            seek.beforeBoardId != null -> capabilities.supports("boards", "board-before-anchors")
            seek.anchorBoardId != null -> capabilities.supports("boards", "board-anchors")
            else -> capabilities.supports("boards")
        }

    private fun validateSeek(
        response: BoardCatalogWire,
        cursor: String?,
        seek: BoardCatalogSeek,
    ) {
        require(
            response.isAnchoredWindow == (seek.anchorBoardId != null || seek.beforeBoardId != null),
        ) { "The board anchor was not preserved." }
        require(
            response.items
                .map { it.id }
                .distinct()
                .size == response.items.size,
        ) { "Board identities were repeated." }
        if (cursor == null && seek.anchorBoardId != null) {
            require(response.items.firstOrNull()?.id == seek.anchorBoardId) { "The requested board anchor was not returned." }
        }
        require(
            seek.beforeBoardId == null || response.items.none { it.id == seek.beforeBoardId },
        ) { "The exclusive board boundary was returned." }
    }

    private fun mapPage(
        response: BoardCatalogWire,
        workspaceId: Int,
        includeArchived: Boolean,
        cursor: String?,
    ): BoardCatalogPage {
        require(response.collectionVersion.isNotBlank())
        require(response.items.size <= PAGE_SIZE)
        require(response.nextCursor?.isNotBlank() != false)
        if (cursor == null) {
            require(requireNotNull(response.totalCount) >= response.items.size)
            val counts = requireNotNull(response.counts) { "Complete board totals are unavailable." }
            require(counts.activeCount >= 0 && counts.archivedCount >= 0)
        }
        val items =
            response.items.map { item ->
                require(item.id > 0 && item.workspaceId == workspaceId && item.taskCount >= 0)
                require(includeArchived || item.archivedAt == null)
                BoardCatalogItem(item.id, workspaceId, item.name, item.notesPreview, item.createdAt, item.archivedAt, item.taskCount)
            }
        return BoardCatalogPage(
            CollectionPage(items, response.nextCursor, response.collectionVersion, response.totalCount),
            response.counts?.activeCount,
            response.counts?.archivedCount,
            response.isAnchoredWindow,
        )
    }

    suspend fun metadata(
        workspaceId: Int,
        boardId: Int,
    ): Board {
        require(workspaceId > 0 && boardId > 0)
        require(capabilities.supports("boards")) { "This server does not support the required board collection contract." }
        val board = api.boardMetadata(workspaceId, boardId)
        require(board.id == boardId && board.workspaceId == workspaceId)
        return board
    }
}

internal data class BoardCatalogSeek(
    val anchorBoardId: Int? = null,
    val beforeBoardId: Int? = null,
) {
    init {
        require(anchorBoardId == null || anchorBoardId > 0)
        require(beforeBoardId == null || beforeBoardId > 0)
        require(anchorBoardId == null || beforeBoardId == null)
    }
}

private const val MAX_QUERY_LENGTH = 500
private const val PAGE_SIZE = 50
