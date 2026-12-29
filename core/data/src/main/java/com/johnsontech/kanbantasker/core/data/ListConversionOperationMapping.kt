package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.ListConversionOperation
import com.johnsontech.kanbantasker.core.model.ListConversionOutcome
import com.johnsontech.kanbantasker.core.network.ListConversionOperationWire

internal fun conversionOperation(
    response: ListConversionOperationWire,
    operationId: String,
): ListConversionOperation {
    require(response.operationId == operationId) { "The conversion receipt belongs to a different operation." }
    val outcome =
        when (response.outcome) {
            "completed" -> ListConversionOutcome.COMPLETED
            "notFound" -> ListConversionOutcome.NOT_FOUND
            "expired" -> ListConversionOutcome.EXPIRED
            "resultUnavailable" -> ListConversionOutcome.RESULT_UNAVAILABLE
            else -> error("The conversion receipt outcome is not supported.")
        }
    if (outcome == ListConversionOutcome.COMPLETED) require(requireNotNull(response.taskId) > 0)
    return ListConversionOperation(operationId, outcome, response.taskId)
}
