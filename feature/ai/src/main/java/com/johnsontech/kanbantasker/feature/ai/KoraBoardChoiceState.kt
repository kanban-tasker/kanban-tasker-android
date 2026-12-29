package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.ui.BoardChoiceState

data class KoraBoardChoiceState(
    val visible: Boolean = false,
    val selecting: Boolean = false,
    val page: BoardChoiceState = BoardChoiceState(),
    val error: AppError? = null,
)
