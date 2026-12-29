package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.ui.BoardChoiceActions
import com.johnsontech.kanbantasker.core.ui.BoardChoiceState
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions

enum class AgendaQuickTaskPicker {
    NONE,
    WORKSPACE,
    BOARD,
}

data class AgendaQuickTaskState(
    val picker: AgendaQuickTaskPicker = AgendaQuickTaskPicker.NONE,
    val loading: Boolean = false,
    val workspaceId: Int? = null,
    val workspaceName: String? = null,
    val boards: List<Board> = emptyList(),
    val failure: AppError? = null,
    val boardChoices: BoardChoiceState? = null,
)

data class AgendaBoardRequirement(
    val workspaceId: Int?,
    val message: String,
)

data class AgendaQuickTaskActions(
    val request: () -> Unit,
    val selectWorkspace: (Int) -> Unit,
    val selectBoard: (Int) -> Unit,
    val retryBoards: () -> Unit,
    val dismissPicker: () -> Unit,
    val confirmOpenBoards: () -> Unit,
    val dismissBoardRequirement: () -> Unit,
    val workspaceChoices: WorkspaceChoiceActions = WorkspaceChoiceActions(),
    val boardChoices: BoardChoiceActions = BoardChoiceActions(),
)

internal sealed interface AgendaQuickTaskResolution {
    data class OpenEditor(
        val board: Board,
    ) : AgendaQuickTaskResolution

    data class ChooseBoard(
        val boards: List<Board>,
    ) : AgendaQuickTaskResolution

    data object BoardRequired : AgendaQuickTaskResolution
}

internal object AgendaQuickTaskPolicy {
    fun resolve(
        boards: List<Board>,
        openSingleBoardDirectly: Boolean,
    ): AgendaQuickTaskResolution {
        val eligible = boards.filter { it.archivedAt == null }
        return when {
            eligible.isEmpty() -> AgendaQuickTaskResolution.BoardRequired
            openSingleBoardDirectly && eligible.size == 1 -> AgendaQuickTaskResolution.OpenEditor(eligible.single())
            else -> AgendaQuickTaskResolution.ChooseBoard(eligible)
        }
    }
}
