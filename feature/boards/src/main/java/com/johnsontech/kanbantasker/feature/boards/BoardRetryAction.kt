package com.johnsontech.kanbantasker.feature.boards

sealed interface BoardRetryAction {
    data object Refresh : BoardRetryAction
}

sealed interface BoardsRetryAction {
    data object Refresh : BoardsRetryAction

    data class SelectWorkspace(
        val workspaceId: Int,
    ) : BoardsRetryAction

    data class Archive(
        val boardId: Int,
    ) : BoardsRetryAction
}
