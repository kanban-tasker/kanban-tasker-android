package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.serialization.Serializable

object BoardColumnMutationRequests {
    @Serializable data class Write(
        val column: KanbanColumn,
        val collectionVersion: String,
    )

    @Serializable data class Position(
        val collectionVersion: String,
        val beforeColumnId: Int? = null,
        val afterColumnId: Int? = null,
        val direction: Int? = null,
    )

    @Serializable data class Remove(
        val collectionVersion: String,
        val deleteTasks: Boolean,
    )

    @Serializable data class Order(
        val collectionVersion: String,
        val moves: List<Move>,
    )

    @Serializable data class Move(
        val columnId: Int,
        val beforeColumnId: Int? = null,
        val afterColumnId: Int? = null,
        val direction: Int? = null,
    )
}

@Serializable
data class BoardColumnMutationWire(
    val column: KanbanColumn? = null,
    val collectionVersion: String,
)
