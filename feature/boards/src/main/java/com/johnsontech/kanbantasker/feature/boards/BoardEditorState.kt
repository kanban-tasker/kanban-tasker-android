package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board

data class BoardEditorState(
    val visible: Boolean = false,
    val original: Board? = null,
    val name: String = "",
    val description: String = "",
    val submitting: Boolean = false,
    val error: AppError? = null,
    val metadataPending: Boolean = false,
    val uncertainCreate: Boolean = false,
) {
    val isCreate: Boolean get() = original == null
    val canSubmit: Boolean get() = name.isNotBlank() && !submitting && !metadataPending && !uncertainCreate

    companion object {
        fun create(): BoardEditorState = BoardEditorState(visible = true)

        fun edit(board: Board): BoardEditorState =
            BoardEditorState(
                visible = true,
                original = board,
                name = board.name,
                description = board.notes.orEmpty(),
            )
    }
}
