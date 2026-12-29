package com.johnsontech.kanbantasker.core.data

import android.content.Context
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.domain.TaskDisplayPreferencesRepository
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.model.TaskDisplayPreferences
import com.johnsontech.kanbantasker.core.model.normalizeDescriptionLines
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** Installation-local display values only; no account data or server synchronization. */
@Singleton
class LocalTaskDisplayPreferences
    @Inject
    constructor(
        @ApplicationContext context: Context,
        environment: EnvironmentConfig,
    ) : TaskDisplayPreferencesRepository {
        private val storage = context.getSharedPreferences("task_display_${environment.name}", Context.MODE_PRIVATE)
        private val state = MutableStateFlow(read())
        override val preferences = state.asStateFlow()

        private fun read() =
            TaskDisplayPreferences(
                boardDescriptionLines = readLines("board_lines", 2),
                agendaDescriptionLines = readLines("agenda_lines", 4),
                detailedPages = AgendaDisplayPage.entries.filter { storage.all["detailed_${it.name}"] == true }.toSet(),
                boardDetailed = storage.all["board_detailed"] as? Boolean ?: true,
                boardLayout = BoardLayout.entries.firstOrNull { it.name == storage.all["board_layout"] },
            )

        private fun readLines(
            key: String,
            fallback: Int,
        ) = normalizeDescriptionLines((storage.all[key] as? Int) ?: fallback)

        override fun setBoardDetailed(detailed: Boolean) {
            storage.edit().putBoolean("board_detailed", detailed).apply()
            state.update { it.copy(boardDetailed = detailed) }
        }

        override fun setBoardLayout(layout: BoardLayout) {
            storage.edit().putString("board_layout", layout.name).apply()
            state.update { it.copy(boardLayout = layout) }
        }

        override fun setDescriptionLines(
            board: Boolean,
            lines: Int,
        ) {
            val normalized = normalizeDescriptionLines(lines)
            storage.edit().putInt(if (board) "board_lines" else "agenda_lines", normalized).apply()
            state.update { if (board) it.copy(boardDescriptionLines = normalized) else it.copy(agendaDescriptionLines = normalized) }
        }

        override fun setDetailed(
            page: AgendaDisplayPage,
            detailed: Boolean,
        ) {
            storage.edit().putBoolean("detailed_${page.name}", detailed).apply()
            state.update { it.copy(detailedPages = if (detailed) it.detailedPages + page else it.detailedPages - page) }
        }
    }
