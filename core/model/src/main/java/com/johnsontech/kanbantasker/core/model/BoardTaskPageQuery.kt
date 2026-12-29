package com.johnsontech.kanbantasker.core.model

data class BoardTaskPageQuery(
    val boardId: Int,
    val effectiveColumnId: Int,
    val query: String = "",
    val archive: String = "active",
    val sort: String = "manual",
    val timeZoneId: String = "UTC",
    val cursor: String? = null,
    val anchorTaskId: Int? = null,
    val beforeTaskId: Int? = null,
)
