package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class BoardTaskMoveWire(
    val effectiveColumnId: Int,
    val category: String,
    val collectionVersion: String,
    val clientMoveId: String,
    val beforeTaskId: Int? = null,
    val afterTaskId: Int? = null,
)
