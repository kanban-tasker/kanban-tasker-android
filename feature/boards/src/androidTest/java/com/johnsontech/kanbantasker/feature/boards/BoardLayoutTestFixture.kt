package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn

internal object BoardLayoutTestFixture {
    fun state(): BoardUiState {
        val columns =
            listOf("Open", "Review", "Done").mapIndexed { index, name ->
                BoardColumnSummary(KanbanColumn(index + 1, 9, name, index), 1, name)
            }
        return BoardUiState(
            workspaceId = 1,
            boardId = 9,
            read =
                BoardReadState(
                    board = Board(9, name = "Layout acceptance", workspaceId = 1),
                    owner = CollectionOwner("test", 1, 1, 1),
                    headers = BoardHeaderWindowState(items = columns, totalCount = 3, loaded = true),
                    tasks = BoardTaskWindowsState(columns = columns.associate { it.column.id to window(it) }),
                ),
        )
    }

    private fun window(column: BoardColumnSummary): BoardTaskWindowEntry {
        val id = column.column.id
        val card = task(id, "Card $id").copy(category = column.column.columnName, descriptionPreview = "Details for card $id")
        return BoardTaskWindowEntry(id.toLong(), BoardTaskWindowState(items = listOf(card), loaded = true))
    }

    fun actions(moves: MutableList<BoardDropIntent>) =
        BoardContentActions(
            refresh = {},
            search = {},
            toggleArchived = {},
            sort = {},
            selectColumn = {},
            toggleColumn = {},
            moveTask = { moves.add(it) },
            showTaskReorder = {},
            hideTaskReorder = {},
            dismissTaskOrderDiscard = {},
            discardTaskOrder = {},
            moveTaskInDraft = { _, _ -> },
            saveTaskOrder = {},
            clearError = {},
        )

    fun columnActions() =
        BoardColumnActions(
            showManager = {},
            hideManager = {},
            create = {},
            edit = {},
            dismissEditor = {},
            updateName = {},
            updateWipLimit = {},
            updateCompleted = {},
            updateArchive = {},
            save = {},
            delete = {},
            move = { _, _ -> },
            saveOrder = {},
            dismissOrderDiscard = {},
            discardOrder = {},
        )

    fun task(
        id: Int,
        title: String,
    ) = BoardTaskSummary(
        id,
        9,
        title,
        "",
        if (id < 3) "Open" else "Review",
        id.toLong(),
        "None",
        "",
        false,
        false,
        null,
        null,
        null,
        null,
        0,
        0,
        0,
        "None",
        emptyList(),
    )
}
