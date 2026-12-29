package com.johnsontech.kanbantasker.feature.boards

internal object TaskEditorSelectionPresentationPolicy {
    fun board(state: TaskEditorUiState): TaskEditorSelectionPresentation<TaskBoardOption> =
        TaskEditorSelectionPresentation(
            label = "Board",
            selectedText = state.boardOptions.firstOrNull { it.id == state.boardId }?.name ?: "Choose a board",
            options = state.boardOptions.map { EditorSelectionOption(it, it.name) },
            isError = !state.boardIsValid,
            supportingText =
                if (state.boardIsValid) {
                    null
                } else {
                    "This task references a board that is no longer available. Choose an active board to save."
                },
            enabled = !state.locationBusy,
        )

    fun categorySupportingText(state: TaskEditorUiState): String? =
        if (state.categoryIsValid) {
            null
        } else {
            "This task references a column that is no longer available. Choose a current column to save."
        }

    fun recurrenceTarget(state: TaskEditorUiState): TaskEditorSelectionPresentation<TaskColumnOption?> =
        TaskEditorSelectionPresentation(
            label = "New task column",
            selectedText = state.recurrenceTargetColumn ?: "None",
            options =
                listOf(EditorSelectionOption<TaskColumnOption?>(null, "None")) +
                    state.columnOptions.map { EditorSelectionOption<TaskColumnOption?>(it, it.name) },
            isError = !state.recurrenceTargetIsValid,
            supportingText = recurrenceTargetSupportingText(state),
            enabled = state.boardIsValid && !state.locationBusy,
        )

    private fun recurrenceTargetSupportingText(state: TaskEditorUiState): String =
        if (state.recurrenceTargetIsValid) {
            "Optional. New recurring tasks otherwise stay in the selected task column."
        } else {
            "The previous recurrence target is unavailable. Choose a current column or None."
        }
}
