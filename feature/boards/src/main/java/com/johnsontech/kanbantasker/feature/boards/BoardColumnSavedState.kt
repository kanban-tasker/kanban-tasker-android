package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn

internal data class RestoredColumnManagerState(
    val visible: Boolean,
    val editor: BoardColumnEditorState,
    val manager: ColumnManagerUiState = ColumnManagerUiState(),
    val taskReorder: TaskReorderUiState = TaskReorderUiState(),
)

/** Persists the column-manager route and user-entered editor primitives, never operation state. */
internal class BoardColumnSavedState(
    private val savedState: SavedStateHandle,
) {
    private var owner: CollectionOwner? = null

    fun bindOwner(next: CollectionOwner?) {
        val sameAccount =
            next != null &&
                savedState.get<String>(OWNER_ENVIRONMENT_KEY) == next.environment &&
                savedState.get<Int>(OWNER_ACCOUNT_KEY) == next.accountId
        if (!sameAccount) clear()
        owner = next
    }

    fun restore(
        workspaceId: Int,
        boardId: Int,
    ): RestoredColumnManagerState {
        if (!ownsRoute(workspaceId, boardId)) {
            clear()
            return RestoredColumnManagerState(false, BoardColumnEditorState())
        }
        return RestoredColumnManagerState(
            visible = savedState.get<Boolean>(MANAGER_VISIBLE_KEY) == true,
            editor = restoreEditor(),
            manager = restoreColumnManager(),
            taskReorder = restoreTaskReorder(),
        )
    }

    @Suppress("LongParameterList")
    fun persist(
        workspaceId: Int,
        boardId: Int,
        managerVisible: Boolean,
        editor: BoardColumnEditorState,
        manager: ColumnManagerUiState,
        taskReorder: TaskReorderUiState,
    ) {
        if (!managerVisible && !editor.visible && !taskReorder.visible) {
            clear()
            return
        }
        savedState[ACTIVE_KEY] = true
        savedState[OWNER_ENVIRONMENT_KEY] = owner?.environment
        savedState[OWNER_ACCOUNT_KEY] = owner?.accountId
        savedState[WORKSPACE_ID_KEY] = workspaceId
        savedState[BOARD_ID_KEY] = boardId
        savedState[MANAGER_VISIBLE_KEY] = managerVisible
        savedState[COLUMN_AUTHORITATIVE_ORDER_KEY] = manager.authoritativeOrder.toIntArray()
        savedState[COLUMN_DRAFT_ORDER_KEY] = manager.draftOrder.toIntArray()
        savedState[TASK_REORDER_COLUMN_ID_KEY] = taskReorder.columnId
        savedState[TASK_AUTHORITATIVE_ORDER_KEY] = taskReorder.authoritativeTaskIds.toIntArray()
        savedState[TASK_DRAFT_ORDER_KEY] = taskReorder.draftTaskIds.toIntArray()
        savedState[EDITOR_VISIBLE_KEY] = editor.visible
        if (!editor.visible) {
            EDITOR_KEYS.forEach { key -> savedState.remove<Any?>(key) }
        } else {
            savedState[COLUMN_ID_KEY] = editor.id
            savedState[NAME_KEY] = editor.name
            savedState[WIP_LIMIT_KEY] = editor.wipLimit
            savedState[COMPLETED_KEY] = editor.completed
            savedState[ARCHIVE_KEY] = editor.archive
            savedState[CONFIRMATION_REQUIRED_KEY] = editor.confirmationRequired
        }
    }

    fun clear() {
        KEYS.forEach { key -> savedState.remove<Any?>(key) }
    }

    fun bindAuthoritativeColumn(
        editor: BoardColumnEditorState,
        columns: List<KanbanColumn>,
    ): BoardColumnEditorState {
        if (!editor.visible || editor.id == 0 || editor.submitting) return editor
        val column = columns.firstOrNull { column -> column.id == editor.id }
        if (column != null) return editor.copy(original = column)
        // Absence from a retained window is not evidence that the column was deleted.
        return editor
    }

    private fun ownsRoute(
        workspaceId: Int,
        boardId: Int,
    ): Boolean =
        savedState.get<Boolean>(ACTIVE_KEY) == true &&
            savedState.get<Int>(WORKSPACE_ID_KEY) == workspaceId &&
            savedState.get<Int>(BOARD_ID_KEY) == boardId

    private fun restoreEditor(): BoardColumnEditorState {
        if (savedState.get<Boolean>(EDITOR_VISIBLE_KEY) != true) return BoardColumnEditorState()
        return BoardColumnEditorState(
            visible = true,
            id = savedState.get<Int>(COLUMN_ID_KEY) ?: 0,
            name = savedState.get<String>(NAME_KEY).orEmpty(),
            wipLimit = savedState.get<String>(WIP_LIMIT_KEY) ?: "0",
            completed = savedState.get<Boolean>(COMPLETED_KEY) == true,
            archive = savedState.get<Boolean>(ARCHIVE_KEY) == true,
            confirmationRequired = savedState.get<Boolean>(CONFIRMATION_REQUIRED_KEY) == true,
        )
    }

    private fun restoreColumnManager() =
        ColumnManagerUiState(
            authoritativeOrder = savedState.get<IntArray>(COLUMN_AUTHORITATIVE_ORDER_KEY)?.toList().orEmpty(),
            draftOrder = savedState.get<IntArray>(COLUMN_DRAFT_ORDER_KEY)?.toList().orEmpty(),
        )

    private fun restoreTaskReorder() =
        TaskReorderUiState(
            columnId = savedState.get<Int>(TASK_REORDER_COLUMN_ID_KEY),
            authoritativeTaskIds = savedState.get<IntArray>(TASK_AUTHORITATIVE_ORDER_KEY)?.toList().orEmpty(),
            draftTaskIds = savedState.get<IntArray>(TASK_DRAFT_ORDER_KEY)?.toList().orEmpty(),
        )
}

private const val ACTIVE_KEY = "board_columns_active"
private const val OWNER_ENVIRONMENT_KEY = "board_columns_owner_environment"
private const val OWNER_ACCOUNT_KEY = "board_columns_owner_account"
private const val WORKSPACE_ID_KEY = "board_columns_workspace_id"
private const val BOARD_ID_KEY = "board_columns_board_id"
private const val MANAGER_VISIBLE_KEY = "board_columns_manager_visible"
private const val EDITOR_VISIBLE_KEY = "board_columns_editor_visible"
private const val COLUMN_ID_KEY = "board_columns_column_id"
private const val NAME_KEY = "board_columns_name"
private const val WIP_LIMIT_KEY = "board_columns_wip_limit"
private const val COMPLETED_KEY = "board_columns_completed"
private const val ARCHIVE_KEY = "board_columns_archive"
private const val CONFIRMATION_REQUIRED_KEY = "board_columns_confirmation_required"
private const val COLUMN_AUTHORITATIVE_ORDER_KEY = "board_columns_authoritative_order"
private const val COLUMN_DRAFT_ORDER_KEY = "board_columns_draft_order"
private const val TASK_REORDER_COLUMN_ID_KEY = "board_tasks_reorder_column_id"
private const val TASK_AUTHORITATIVE_ORDER_KEY = "board_tasks_authoritative_order"
private const val TASK_DRAFT_ORDER_KEY = "board_tasks_draft_order"

private val EDITOR_KEYS =
    listOf(
        COLUMN_ID_KEY,
        NAME_KEY,
        WIP_LIMIT_KEY,
        COMPLETED_KEY,
        ARCHIVE_KEY,
        CONFIRMATION_REQUIRED_KEY,
    )

private val KEYS =
    listOf(
        ACTIVE_KEY,
        OWNER_ENVIRONMENT_KEY,
        OWNER_ACCOUNT_KEY,
        WORKSPACE_ID_KEY,
        BOARD_ID_KEY,
        MANAGER_VISIBLE_KEY,
        EDITOR_VISIBLE_KEY,
        COLUMN_AUTHORITATIVE_ORDER_KEY,
        COLUMN_DRAFT_ORDER_KEY,
        TASK_REORDER_COLUMN_ID_KEY,
        TASK_AUTHORITATIVE_ORDER_KEY,
        TASK_DRAFT_ORDER_KEY,
    ) + EDITOR_KEYS
