package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class BoardColumnSummaryWire(
    val id: Int,
    val boardId: Int,
    val name: String,
    val groupKey: String,
    val position: Int,
    val maxTaskLimit: Int,
    val width: Double,
    val colorHex: String,
    val isArchive: Boolean,
    val isCompleted: Boolean,
    val isFuture: Boolean,
    val taskCount: Long,
    val defaultCategory: String? = null,
)
