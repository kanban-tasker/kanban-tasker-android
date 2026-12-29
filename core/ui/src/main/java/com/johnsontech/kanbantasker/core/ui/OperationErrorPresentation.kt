package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError

enum class OperationErrorAction {
    RETRY,
    VIEW_PLANS,
}

data class OperationErrorPresentation(
    val title: String,
    val message: String,
    val action: OperationErrorAction,
    val actionLabel: String,
)

object OperationErrorPresentationPolicy {
    fun present(
        error: AppError,
        hostedCatalog: Boolean = true,
    ): OperationErrorPresentation =
        when (error) {
            is AppError.FeatureDenied -> FeatureDeniedPresentationPolicy.present(error, hostedCatalog)
            is AppError.NotFound -> retry("Item unavailable", error.message)
            else -> presentOperationFailure(error)
        }

    private fun presentOperationFailure(error: AppError): OperationErrorPresentation =
        when (error) {
            is AppError.Network -> retry("Kanban Cloud is unavailable", error.message)
            is AppError.RateLimited -> retry("Please wait before retrying", error.message)
            is AppError.Authentication -> retry("Sign-in required", error.message)
            is AppError.Access -> retry("Cloud access unavailable", error.message)
            is AppError.Validation -> retry("Check your changes", error.message)
            is AppError.Conflict -> retry("Changes could not be saved", error.message)
            is AppError.Storage -> retry("Storage unavailable", error.message)
            else -> retry("Something went wrong", error.message)
        }

    private fun retry(
        title: String,
        message: String,
    ) = OperationErrorPresentation(
        title = title,
        message = message,
        action = OperationErrorAction.RETRY,
        actionLabel = "Try again",
    )
}
