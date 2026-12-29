package com.johnsontech.kanbantasker.core.model

data class ConfiguredColumnSelectionQuery(
    val name: String? = null,
    val columnId: Int? = null,
)

/** Selected/default metadata is independent of a filtered or evicted discovery window. */
data class ConfiguredColumnSelection(
    val selected: KanbanColumn?,
    val defaultCategory: String,
    val firstConfiguredColumn: KanbanColumn?,
    val collectionVersion: String,
)
