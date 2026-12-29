package com.johnsontech.kanbantasker.ui

import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import org.junit.Assert.assertEquals
import org.junit.Test

class AccountDeletionNoticeTest {
    @Test
    fun appleRevocationWarningUsesClientOwnedManualCleanupGuidance() {
        val result =
            AccountDeletionResult(
                deleted = true,
                message = "Server text that must not be shown.",
                warnings = listOf("Raw server warning that must not be shown."),
                warningCodes = listOf("APPLE_REVOKE_FAILED"),
            )

        assertEquals(
            "Account deleted, but Apple access could not be revoked automatically. " +
                "Remove Kanban Tasker manually from Sign in with Apple in your Apple Account settings.",
            accountDeletionCompletionNotice(result),
        )
    }

    @Test
    fun ordinaryDeletionUsesNormalizedSuccessMessage() {
        assertEquals(
            "Account deleted.",
            accountDeletionCompletionNotice(AccountDeletionResult(deleted = true, message = "  Account deleted.  ")),
        )
    }

    @Test
    fun subscriptionCancellationWarningRemainsVisibleAfterDeletion() {
        val notice =
            accountDeletionCompletionNotice(
                AccountDeletionResult(
                    deleted = true,
                    warnings = listOf("Private provider detail"),
                    warningCodes = listOf("google_play_subscription_external_management_required"),
                ),
            )
        org.junit.Assert.assertTrue(notice.contains("Deleting Kanban does not cancel it."))
        org.junit.Assert.assertFalse(notice.contains("Private provider detail"))
    }
}
