package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError

/** Converts server-authoritative feature denial metadata into safe user-facing feedback. */
object FeatureDeniedPresentationPolicy {
    fun present(
        error: AppError.FeatureDenied,
        hostedCatalog: Boolean = true,
    ): OperationErrorPresentation {
        if (error.billingState.isUnavailable()) {
            return retry(
                title = "Billing is temporarily unavailable",
                message = "Your access could not be verified. Try again shortly.",
            )
        }
        if (!error.billingState.isPlanLimited()) {
            return safeFallback()
        }
        val content = planLimitContent[error.feature] ?: return safeFallback()
        if (!hostedCatalog && error.feature in hostedPlanFeatures) {
            return OperationErrorPresentation(
                title = "Feature unavailable",
                message = "Your server plan does not include this feature.",
                action = OperationErrorAction.VIEW_PLANS,
                actionLabel = "View plans",
            )
        }
        return OperationErrorPresentation(
            title = content.title,
            message = error.message.usefulOr(content.fallbackMessage),
            action = OperationErrorAction.VIEW_PLANS,
            actionLabel = "View plans",
        )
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

    private fun safeFallback() =
        retry(
            title = "Action unavailable",
            message = "This action could not be completed. Please try again.",
        )
}

private val unavailableBillingStates = setOf("unavailable", "unknown", "error", "billing_unavailable")

private fun String?.isUnavailable(): Boolean = this?.lowercase() in unavailableBillingStates

private fun String?.isPlanLimited(): Boolean = this?.lowercase() in setOf("limited", "required")

private data class PlanLimitContent(
    val title: String,
    val fallbackMessage: String,
)

private val hostedPlanFeatures =
    setOf("workspace_access", "attachments", "attachments.enabled", "ai_assistant", "integrations.microsoft_todo")

private val planLimitContent =
    mapOf(
        "max_workspaces" to
            PlanLimitContent(
                title = "Workspace limit reached",
                fallbackMessage = "Your current plan does not include another workspace.",
            ),
        "max_boards" to PlanLimitContent("Board limit reached", "Your current plan does not include another board."),
        "max_tasks" to PlanLimitContent("Task limit reached", "Your current plan does not include another task."),
        "max_lists" to PlanLimitContent("List limit reached", "Your current plan does not include another list."),
        "max_list_items" to
            PlanLimitContent(
                title = "List item limit reached",
                fallbackMessage = "Your current plan does not include another list item.",
            ),
        "workspace_access" to
            PlanLimitContent(
                title = "Personal plan required",
                fallbackMessage = "A Personal subscription is required for Kanban Cloud access.",
            ),
        "attachments" to
            PlanLimitContent(
                title = "Attachments require Personal",
                fallbackMessage = "Attachments are included with the Personal plan.",
            ),
        "attachments.enabled" to
            PlanLimitContent(
                title = "Attachments require Personal",
                fallbackMessage = "Attachments are included with the Personal plan.",
            ),
        "attachments.storage_bytes" to
            PlanLimitContent(
                title = "Attachment storage limit reached",
                fallbackMessage = "Your current plan does not include additional attachment storage.",
            ),
        "ai_assistant" to PlanLimitContent("Kora requires Personal", "Kora is included with the Personal plan."),
        "ai_credits" to PlanLimitContent("AI credits required", "You are out of AI credits."),
        "integrations.microsoft_todo" to
            PlanLimitContent(
                title = "Microsoft To Do requires Personal",
                fallbackMessage = "Microsoft To Do is included with the Personal plan.",
            ),
    )

private fun String.usefulOr(fallback: String): String =
    trim().takeIf { it.isNotEmpty() && !it.startsWith("Request failed (402)") } ?: fallback
