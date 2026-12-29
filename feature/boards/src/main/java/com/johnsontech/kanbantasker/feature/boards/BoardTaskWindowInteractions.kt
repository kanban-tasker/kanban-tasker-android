package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.ui.geometry.Offset
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary

internal data class BoardTaskWindowInteractions(
    val open: (Int) -> Unit,
    val moveSheet: (BoardTaskSummary) -> Unit,
    val dragStart: (BoardTaskSummary, Int, Offset) -> Unit,
    val drag: (Offset) -> Unit,
    val dragEnd: () -> Unit,
    val dragCancel: () -> Unit,
)
