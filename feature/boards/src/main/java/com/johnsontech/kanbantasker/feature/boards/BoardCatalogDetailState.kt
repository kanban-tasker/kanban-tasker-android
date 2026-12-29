package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem

data class BoardCatalogDetailState(
    val selection: BoardCatalogItem? = null,
    val board: Board? = null,
    val loading: Boolean = false,
    val error: AppError? = null,
)
