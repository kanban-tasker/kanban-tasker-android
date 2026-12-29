package com.johnsontech.kanbantasker.core.model

data class ListConversionOperation(
    val operationId: String,
    val outcome: ListConversionOutcome,
    val taskId: Int?,
)

enum class ListConversionOutcome { COMPLETED, NOT_FOUND, EXPIRED, RESULT_UNAVAILABLE }
