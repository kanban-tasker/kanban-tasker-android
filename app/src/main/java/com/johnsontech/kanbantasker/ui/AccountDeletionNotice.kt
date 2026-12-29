package com.johnsontech.kanbantasker.ui

import com.johnsontech.kanbantasker.core.model.AccountDeletionResult

private val APPLE_REVOCATION_WARNING_CODES =
    setOf(
        "apple_revoke_missing_authorization_code",
        "apple_revoke_not_configured",
        "apple_revoke_failed",
    )

internal fun accountDeletionCompletionNotice(result: AccountDeletionResult): String {
    val requiresManualAppleCleanup =
        result.warningCodes.any { code -> code.trim().lowercase() in APPLE_REVOCATION_WARNING_CODES }
    val message =
        if (requiresManualAppleCleanup) {
            "Account deleted, but Apple access could not be revoked automatically. " +
                "Remove Kanban Tasker manually from Sign in with Apple in your Apple Account settings."
        } else {
            result.message?.trim()?.takeIf(String::isNotEmpty) ?: "Account deleted."
        }
    val followUps =
        result.warningCodes.mapNotNull { warning ->
            when (warning.trim().lowercase()) {
                "apple_subscription_external_management_required" ->
                    "Manage or cancel any remaining App Store subscription in your Apple account settings. " +
                        "Deleting Kanban does not cancel it."
                "google_play_subscription_external_management_required" ->
                    "Manage or cancel any remaining Google Play subscription in Google Play. Deleting Kanban does not cancel it."
                "billing_provider_cancel_not_supported" -> "A billing provider requires you to manage the subscription directly."
                "billing_provider_contact_anonymization_not_supported" ->
                    "A billing provider requires follow-up to remove retained contact information."
                in APPLE_REVOCATION_WARNING_CODES -> null
                else -> "An account deletion outcome requires support review."
            }
        }
    return (listOf(message) + followUps).distinct().joinToString(" ")
}
