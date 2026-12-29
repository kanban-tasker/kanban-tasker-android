package com.johnsontech.kanbantasker.core.model

data class ConfiguredColumnPageQuery(
    val query: String = "",
    val cursor: String? = null,
    val anchorColumnId: Int? = null,
    val beforeColumnId: Int? = null,
)

data class ConfiguredColumnPage(
    val page: CollectionPage<KanbanColumn>,
    val isAnchoredWindow: Boolean,
)
