package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.ui.geometry.Rect

internal data class BoardTaskWindowCallbacks(
    val viewport: (BoardTaskViewport) -> Unit,
    val previous: () -> Unit,
    val more: () -> Unit,
    val retry: () -> Unit,
    val bounds: (Rect) -> Unit = {},
    val bookmark: (BoardTaskViewport) -> Unit = {},
    val cardBounds: (Int, Rect?) -> Unit = { _, _ -> },
)
