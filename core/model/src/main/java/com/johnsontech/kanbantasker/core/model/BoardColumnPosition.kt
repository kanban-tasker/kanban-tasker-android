package com.johnsontech.kanbantasker.core.model

data class BoardColumnPosition(
    val columnId: Int,
    val beforeColumnId: Int? = null,
    val afterColumnId: Int? = null,
    val direction: Int? = null,
)
