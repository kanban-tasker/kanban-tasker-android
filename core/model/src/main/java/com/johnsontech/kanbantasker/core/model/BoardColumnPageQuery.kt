package com.johnsontech.kanbantasker.core.model

data class BoardColumnPageQuery(
    val query: String = "",
    val archive: String = "active",
    val sort: String = "manual",
    val timeZoneId: String = "UTC",
    val cursor: String? = null,
    val anchorColumnId: Int? = null,
    val beforeColumnId: Int? = null,
)
