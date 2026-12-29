package com.johnsontech.kanbantasker.feature.boards

data class ColumnManagerWindowState(
    val generation: Long = 0,
    val active: Boolean = false,
    val headers: BoardHeaderWindowState = BoardHeaderWindowState(),
    val order: ColumnManagerUiState = ColumnManagerUiState(),
) {
    val ready: Boolean get() = headers.loaded && !headers.loading && headers.error == null && !order.readRequired
}
