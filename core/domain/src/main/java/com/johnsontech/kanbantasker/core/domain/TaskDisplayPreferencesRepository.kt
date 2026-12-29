package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import kotlinx.coroutines.flow.StateFlow

interface TaskDisplayPreferencesRepository {
    val preferences: StateFlow<TaskDisplayPreferences>

    fun setBoardDetailed(detailed: Boolean)

    fun setBoardLayout(layout: BoardLayout)

    fun setDescriptionLines(
        board: Boolean,
        lines: Int,
    )

    fun setDetailed(
        page: AgendaDisplayPage,
        detailed: Boolean,
    )
}
