package com.johnsontech.kanbantasker.feature.boards

internal enum class BoardsContentMode {
    LOADING,
    ERROR,
    CHOOSE_WORKSPACE,
    NO_SEARCH_RESULTS,
    EMPTY,
    CONTENT,
}

internal fun BoardsUiState.contentMode(): BoardsContentMode =
    when {
        isInitialLoading() -> BoardsContentMode.LOADING
        hasBlockingError() -> BoardsContentMode.ERROR
        workspaceId == null -> BoardsContentMode.CHOOSE_WORKSPACE
        hasNoSearchResults() -> BoardsContentMode.NO_SEARCH_RESULTS
        libraryBoards.isEmpty() -> BoardsContentMode.EMPTY
        else -> BoardsContentMode.CONTENT
    }

private fun BoardsUiState.isInitialLoading(): Boolean = libraryBoards.isEmpty() && loading

private fun BoardsUiState.hasBlockingError(): Boolean = libraryBoards.isEmpty() && error != null

private fun BoardsUiState.hasNoSearchResults(): Boolean = search.isNotBlank() && libraryBoards.isEmpty()
