package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner

/** Exact authenticated board/filter scope; visible columns are deliberately not part of this identity. */
internal data class BoardTaskWindowSelection(
    val owner: CollectionOwner,
    val workspaceId: Int,
    val boardId: Int,
    val filters: BoardColumnPageQuery = BoardColumnPageQuery(),
) {
    init {
        require(workspaceId > 0 && boardId > 0)
        require(filters.cursor == null && filters.anchorColumnId == null && filters.beforeColumnId == null)
    }

    fun query(
        columnId: Int,
        anchorTaskId: Int?,
    ): BoardTaskPageQuery =
        BoardTaskPageQuery(
            boardId = boardId,
            effectiveColumnId = columnId,
            query = filters.query,
            archive = filters.archive,
            sort = filters.sort,
            timeZoneId = filters.timeZoneId,
            anchorTaskId = anchorTaskId,
        )
}
