package com.johnsontech.kanbantasker.core.model

enum class AgendaDisplayPage { OVERVIEW, TODAY, CALENDAR }

data class TaskDisplayPreferences(
    val boardDescriptionLines: Int = 2,
    val agendaDescriptionLines: Int = 4,
    val detailedPages: Set<AgendaDisplayPage> = emptySet(),
    val boardDetailed: Boolean = true,
    val boardLayout: BoardLayout? = null,
) {
    fun descriptionLines(page: AgendaDisplayPage): Int = if (page in detailedPages) normalizeDescriptionLines(agendaDescriptionLines) else 0
}

fun normalizeDescriptionLines(value: Int): Int = value.coerceIn(1, 10)
