package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.ui.TaskTagPresentationResolver

internal object BoardTagColorNames {
    fun visible(
        state: BoardUiState,
        viewports: Map<Int, BoardTaskViewport>,
    ): Set<String> {
        val cards =
            state.read.tasks.columns.filterKeys { it !in state.collapsedColumns }.flatMap { (id, entry) ->
                visibleRows(entry.window.items, viewports[id])
            }
        val moving = state.moveOverlays.values.map { it.originalTask }
        return names(cards + moving)
    }

    fun retained(state: BoardUiState): Set<String> =
        names(
            state.read.tasks.columns.values
                .flatMap { it.window.items } + state.moveOverlays.values.map { it.originalTask },
        )

    private fun names(cards: List<BoardTaskSummary>): Set<String> =
        cards
            .filter { it.tagDisplay == null }
            .flatMap { task ->
                TaskTagPresentationResolver.parseTagNames(task.tags).take(TaskTagPresentationResolver.DEFAULT_VISIBLE_TAG_COUNT)
            }.toSet()

    private fun visibleRows(
        rows: List<BoardTaskSummary>,
        viewport: BoardTaskViewport?,
    ): List<BoardTaskSummary> {
        val first = rows.indexOfFirst { it.id == viewport?.taskId }.coerceAtLeast(0)
        val last = rows.indexOfFirst { it.id == viewport?.lastTaskId }
        val end = if (last >= first) last + 1 else first + PREVIEW_ROWS
        return rows.subList(first, end.coerceAtMost(rows.size))
    }

    private const val PREVIEW_ROWS = 8
}
