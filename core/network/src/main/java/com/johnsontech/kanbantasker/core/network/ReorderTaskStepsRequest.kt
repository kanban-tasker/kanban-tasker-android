package com.johnsontech.kanbantasker.core.network

import kotlinx.serialization.Serializable

@Serializable
data class ReorderTaskStepsRequest(
    val orderedStepIds: List<Int>,
)
