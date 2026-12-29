package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.serialization.Serializable

@Serializable
data class ColumnCatalogWire(
    val id: Int,
    val boardId: Int,
    val name: String,
    val position: Int,
    val details: KanbanColumn? = null,
)

@Serializable
data class ColumnSelectionWire(
    val selected: ColumnCatalogWire? = null,
    val defaultCategory: String? = null,
    val collectionVersion: String? = null,
    val firstConfiguredColumn: ColumnCatalogWire? = null,
)
