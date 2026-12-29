package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.KanbanColumn

data class BoardColumnEditorState(
    val visible: Boolean = false,
    val id: Int = 0,
    val name: String = "",
    val wipLimit: String = "0",
    val completed: Boolean = false,
    val archive: Boolean = false,
    val original: KanbanColumn? = null,
    val submitting: Boolean = false,
    val confirmationRequired: Boolean = false,
    val error: AppError? = null,
) {
    val isCreate: Boolean get() = id == 0
    val canSubmit: Boolean get() = name.isNotBlank() && !submitting && !confirmationRequired && (isCreate || original != null)

    fun toColumn(boardId: Int): KanbanColumn =
        KanbanColumn(
            id = id,
            boardId = boardId,
            columnName = name.trim(),
            position = original?.position ?: Int.MAX_VALUE,
            maxTaskLimit = wipLimit.toIntOrNull()?.coerceAtLeast(0) ?: 0,
            width = original?.width,
            colorHex = original?.colorHex,
            isArchive = archive,
            isCompleted = completed,
            isFuture = original?.isFuture == true,
        )

    /**
     * Binds a successfully-created server column to this draft. If the follow-up update fails,
     * the next submit updates this exact column instead of creating a duplicate.
     */
    fun bindCreated(column: KanbanColumn): BoardColumnEditorState =
        copy(
            id = column.id,
            original = column,
        )

    companion object {
        fun create(): BoardColumnEditorState = BoardColumnEditorState(visible = true)

        fun edit(column: KanbanColumn): BoardColumnEditorState =
            BoardColumnEditorState(
                visible = true,
                id = column.id,
                name = column.columnName,
                wipLimit = column.maxTaskLimit.toString(),
                completed = column.isCompleted,
                archive = column.isArchive,
                original = column,
            )
    }
}
