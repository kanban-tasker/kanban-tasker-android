package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem

internal data class BoardLibrarySummary(
    val activeTaskCount: Int,
    val archivedTaskCount: Int,
    val highPriorityTaskCount: Int,
)

internal object BoardsLibraryPresentationPolicy {
    fun selectedCatalog(
        visibleBoards: List<BoardCatalogItem>,
        requestedBoardId: Int?,
        previous: BoardCatalogItem?,
    ): BoardCatalogItem? =
        visibleBoards.firstOrNull { it.id == requestedBoardId }
            ?: previous?.takeIf { it.id == requestedBoardId }
            ?: visibleBoards.firstOrNull()

    fun selectedBoard(
        visibleBoards: List<Board>,
        requestedBoardId: Int?,
    ): Board? = visibleBoards.firstOrNull { it.id == requestedBoardId } ?: visibleBoards.firstOrNull()

    /** Board-library projections do not guarantee an embedded task collection. */
    fun summaryIfAvailable(board: Board): BoardLibrarySummary? =
        board.tasks.takeIf { it.isNotEmpty() }?.let { tasks ->
            BoardLibrarySummary(
                activeTaskCount = tasks.count { !it.isArchived },
                archivedTaskCount = tasks.count { it.isArchived },
                highPriorityTaskCount =
                    tasks.count {
                        !it.isArchived && it.effectivePriority.isHighAttention
                    },
            )
        }
}
