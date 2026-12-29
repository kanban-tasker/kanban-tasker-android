package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

/** Durable identity only; item content and credentials never enter this record. */
@Serializable
data class ListConversionRecovery(
    val operationId: String,
    val backend: String,
    val environment: String,
    val accountId: Int,
    val workspaceId: Int,
    val listId: Int,
    val itemId: Int,
    val boardId: Int,
    val columnId: Int,
    val createdAtMillis: Long,
)
