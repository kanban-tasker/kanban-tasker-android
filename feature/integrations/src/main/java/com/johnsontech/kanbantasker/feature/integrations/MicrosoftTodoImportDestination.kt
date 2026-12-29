package com.johnsontech.kanbantasker.feature.integrations

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.BoardChoiceState
import com.johnsontech.kanbantasker.core.ui.ColumnChoiceState
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceState

data class MicrosoftTodoImportDestination(
    val workspaceId: Int? = null,
    val workspaces: List<Workspace> = emptyList(),
    val boards: List<Board> = emptyList(),
    val selectedBoardId: Int? = null,
    val columns: List<KanbanColumn> = emptyList(),
    val selectedColumnName: String? = null,
    val priority: Priority = Priority.NONE,
    val mapImportantToHigh: Boolean = true,
    val preserveDates: Boolean = true,
    val loadingBoards: Boolean = false,
    val loadingColumns: Boolean = false,
    val error: AppError? = null,
    val columnChoices: ColumnChoiceState? = null,
    val columnPickerVisible: Boolean = false,
    val workspaceChoices: WorkspaceChoiceState? = null,
    val boardChoices: BoardChoiceState? = null,
    val catalogPicker: MicrosoftTodoCatalogPicker? = null,
) {
    val selectedWorkspace: Workspace?
        get() = workspaces.firstOrNull { it.id == workspaceId }

    val selectedBoard: Board?
        get() = boards.firstOrNull { it.id == selectedBoardId }

    val selectedColumn: KanbanColumn?
        get() = columns.firstOrNull { it.columnName == selectedColumnName }

    val canImport: Boolean
        get() = workspaceId != null && selectedBoard != null && selectedColumn != null && !isLoading

    val isLoading: Boolean
        get() = loadingBoards || loadingColumns

    fun toOptions(): MicrosoftTodoImportOptions? =
        if (canImport) {
            MicrosoftTodoImportOptions(
                workspaceId = requireNotNull(workspaceId),
                boardId = requireNotNull(selectedBoard).id,
                columnName = requireNotNull(selectedColumn).columnName,
                priority = priority.wireValue,
                mapImportantToHigh = mapImportantToHigh,
                preserveDates = preserveDates,
            )
        } else {
            null
        }
}
