package com.johnsontech.kanbantasker.store

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.feature.boards.BoardHeaderWindowState
import com.johnsontech.kanbantasker.feature.boards.BoardReadState
import com.johnsontech.kanbantasker.feature.boards.BoardTaskWindowEntry
import com.johnsontech.kanbantasker.feature.boards.BoardTaskWindowState
import com.johnsontech.kanbantasker.feature.boards.BoardTaskWindowsState

/** Synthetic display fixture only; production reads are owned repository pages. */
internal fun fixtureBoardRead(
    board: Board,
    columns: List<KanbanColumn>,
    tasks: List<KanbanTask>,
): BoardReadState {
    require(columns.size <= 8 && tasks.size <= 300)
    val summaries =
        tasks.map { task ->
            BoardTaskSummary(
                id = task.id,
                boardId = task.boardId,
                title = task.title,
                descriptionPreview = task.description.orEmpty(),
                category = task.category,
                positionKey = task.positionKey,
                colorKey = task.colorKey.orEmpty(),
                tags = task.tags.orEmpty(),
                isArchived = task.isArchived,
                isTitleCollapsed = false,
                startAt = task.startAt,
                dueAt = task.dueAt,
                endAt = task.endAt,
                finishedAt = task.finishedAt,
                stepCount = task.effectiveChecklistCount,
                completedStepCount = task.effectiveCompletedChecklistCount,
                attachmentCount = 0,
                recurrenceKind = task.recurrenceKind.orEmpty(),
                stepPreview = emptyList(),
            )
        }
    return BoardReadState(
        board = board.copy(tasks = emptyList()),
        headers =
            BoardHeaderWindowState(
                items =
                    columns.map {
                        BoardColumnSummary(
                            it,
                            summaries
                                .count { task ->
                                    task.category == it.columnName
                                }.toLong(),
                            it.columnName,
                        )
                    },
                totalCount = columns.size.toLong(),
                matchedTaskCount = summaries.size.toLong(),
                collectionVersion = "100",
                loaded = true,
            ),
        tasks =
            BoardTaskWindowsState(
                columns =
                    columns.associate { column ->
                        val rows = summaries.filter { it.category == column.columnName }
                        column.id to
                            BoardTaskWindowEntry(
                                1,
                                BoardTaskWindowState(items = rows, collectionVersion = "100", totalCount = rows.size, loaded = true),
                            )
                    },
            ),
    )
}
