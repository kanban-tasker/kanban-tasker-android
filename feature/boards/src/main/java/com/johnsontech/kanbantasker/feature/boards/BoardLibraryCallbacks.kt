package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.model.BoardCatalogItem

internal data class BoardLibraryCallbacks(
    val openBoard: (workspaceId: Int, boardId: Int) -> Unit,
    val edit: (BoardCatalogItem) -> Unit,
    val archive: (BoardCatalogItem) -> Unit,
    val inspect: (BoardCatalogItem) -> Unit = {},
    val rememberViewport: (BoardCatalogViewport) -> Unit = {},
    val loadMore: () -> Unit = {},
)
