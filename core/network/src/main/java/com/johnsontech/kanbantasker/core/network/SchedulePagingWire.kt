package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class SchedulePreparationWire(
    val projectionId: String,
    val status: String,
    val processedTaskCount: Int,
    val occurrenceCount: Int,
    val code: String? = null,
)

@Serializable
data class ScheduleFacetWire(
    val value: String,
    val boardId: Int? = null,
    val workspaceId: Int? = null,
)

@Serializable
data class ScheduleDaysSummaryWire(
    val projectionId: String,
    val days: List<CalendarDayCountWire>,
    val collectionVersion: String,
)
