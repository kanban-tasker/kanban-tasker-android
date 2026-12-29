package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.ListConversionRecovery
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.ui.BoardChoiceState
import com.johnsontech.kanbantasker.core.ui.ColumnChoiceState

data class ListConversionEditorState(
    val workspaceId: Int,
    val listId: Int,
    val itemId: Int,
    val itemTitle: String,
    val selectedBoardId: Int?,
    val columns: List<KanbanColumn> = emptyList(),
    val selectedColumnName: String? = null,
    val loadingColumns: Boolean = false,
    val saving: Boolean = false,
    val failure: AppError? = null,
    val owner: CollectionOwner? = null,
    val boardName: String? = null,
    val selectedColumnId: Int? = null,
    val boardChoices: BoardChoiceState? = null,
    val columnChoices: ColumnChoiceState? = null,
    val picker: ListConversionPicker = ListConversionPicker.NONE,
    val recovery: ListConversionRecovery? = null,
    val recoveryBlocked: Boolean = false,
) {
    val canChooseDestination: Boolean get() = !saving && recovery == null && !recoveryBlocked

    val canSubmit: Boolean
        get() =
            selectedBoardId != null &&
                columns.any { it.columnName == selectedColumnName } &&
                !loadingColumns &&
                !saving &&
                recovery == null &&
                !recoveryBlocked
}

internal fun ListConversionEditorState.submission(): Pair<CollectionOwner, ListConversionTarget>? {
    if (!canSubmit || owner == null || selectedColumnId == null) return null
    return owner to ListConversionTarget(workspaceId, listId, itemId, requireNotNull(selectedBoardId), selectedColumnId)
}

sealed interface ListConversionAction {
    data class Open(
        val listId: Int,
        val item: TaskListItem,
        val expectedOwner: CollectionOwner? = null,
    ) : ListConversionAction

    data class SelectBoard(
        val boardId: Int,
    ) : ListConversionAction

    data class SelectColumn(
        val columnName: String,
    ) : ListConversionAction

    data object Submit : ListConversionAction

    data object Retry : ListConversionAction

    data object Dismiss : ListConversionAction

    data object ShowBoards : ListConversionAction

    data object ShowColumns : ListConversionAction

    data object HidePicker : ListConversionAction

    data class SelectColumnId(
        val columnId: Int,
    ) : ListConversionAction
}

internal class ListConversionSavedState(
    private val handle: SavedStateHandle,
) {
    fun restore(): ListConversionEditorState? {
        val workspaceId = handle.get<Int>(WORKSPACE_ID) ?: return null
        val listId = handle.get<Int>(LIST_ID) ?: return null
        val itemId = handle.get<Int>(ITEM_ID) ?: return null
        return ListConversionEditorState(
            workspaceId = workspaceId,
            listId = listId,
            itemId = itemId,
            itemTitle = handle.get<String>(ITEM_TITLE).orEmpty(),
            selectedBoardId = handle.get(BOARD_ID),
            selectedColumnName = handle.get(COLUMN_NAME),
            loadingColumns = false,
        )
    }

    fun persist(editor: ListConversionEditorState?) {
        if (editor == null) {
            clear()
            return
        }
        handle[WORKSPACE_ID] = editor.workspaceId
        handle[LIST_ID] = editor.listId
        handle[ITEM_ID] = editor.itemId
        handle[ITEM_TITLE] = editor.itemTitle
        handle[BOARD_ID] = editor.selectedBoardId
        handle[COLUMN_NAME] = editor.selectedColumnName
    }

    fun clear() {
        handle.remove<Int>(WORKSPACE_ID)
        handle.remove<Int>(LIST_ID)
        handle.remove<Int>(ITEM_ID)
        handle.remove<String>(ITEM_TITLE)
        handle.remove<Int>(BOARD_ID)
        handle.remove<String>(COLUMN_NAME)
    }

    private companion object {
        const val WORKSPACE_ID = "list_conversion_workspace_id"
        const val LIST_ID = "list_conversion_list_id"
        const val ITEM_ID = "list_conversion_item_id"
        const val ITEM_TITLE = "list_conversion_item_title"
        const val BOARD_ID = "list_conversion_board_id"
        const val COLUMN_NAME = "list_conversion_column_name"
    }
}
