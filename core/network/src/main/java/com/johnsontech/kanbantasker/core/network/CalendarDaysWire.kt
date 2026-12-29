package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class CalendarDayCountWire(
    val date: String,
    val totalCount: Int,
)

@Serializable
data class CalendarDaysSummaryWire(
    val days: List<CalendarDayCountWire>,
    val collectionVersion: String,
)
