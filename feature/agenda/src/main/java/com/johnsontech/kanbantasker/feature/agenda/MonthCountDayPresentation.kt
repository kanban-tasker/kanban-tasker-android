package com.johnsontech.kanbantasker.feature.agenda

import java.time.LocalDate

internal data class MonthCountDayPresentation(
    val date: LocalDate,
    val count: Int,
    val currentMonth: Boolean,
    val selected: Boolean,
    val today: Boolean,
    val contentDescription: String,
    val enabled: Boolean = true,
)
