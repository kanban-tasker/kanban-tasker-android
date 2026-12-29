package com.johnsontech.kanbantasker.core.model

/** Revision-guarded edits use real column IDs, never a partial catalog's indexes. */
sealed interface BoardColumnMutation {
    val boardId: Int
    val collectionVersion: String

    data class Write(
        val column: KanbanColumn,
        override val collectionVersion: String,
    ) : BoardColumnMutation {
        override val boardId: Int get() = column.boardId
    }

    data class Position(
        override val boardId: Int,
        val move: BoardColumnPosition,
        override val collectionVersion: String,
    ) : BoardColumnMutation

    data class Remove(
        override val boardId: Int,
        val columnId: Int,
        val deleteTasks: Boolean,
        override val collectionVersion: String,
    ) : BoardColumnMutation

    data class Order(
        override val boardId: Int,
        val moves: List<BoardColumnPosition>,
        override val collectionVersion: String,
    ) : BoardColumnMutation
}
