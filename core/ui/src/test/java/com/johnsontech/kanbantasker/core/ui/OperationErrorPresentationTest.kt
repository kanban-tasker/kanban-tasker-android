package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import org.junit.Assert.assertEquals
import org.junit.Test

class OperationErrorPresentationTest {
    @Test
    fun independentPlansAvoidPersonalAndPreserveServiceErrorsAndQuotaDetails() {
        val attachment = AppError.FeatureDenied("Upgrade to Personal", "attachments", "limited")
        assertEquals("Attachments require Personal", OperationErrorPresentationPolicy.present(attachment).title)
        val independent = OperationErrorPresentationPolicy.present(attachment, hostedCatalog = false)
        assertEquals("Feature unavailable", independent.title)
        assertEquals("Your server plan does not include this feature.", independent.message)
        assertEquals(OperationErrorAction.VIEW_PLANS, independent.action)
        val outage = AppError.FeatureDenied("", "attachments", "unavailable")
        assertEquals(OperationErrorAction.RETRY, OperationErrorPresentationPolicy.present(outage, hostedCatalog = false).action)
        val quota = AppError.FeatureDenied("Three workspaces allowed.", "max_workspaces", "limited")
        assertEquals(quota.message, OperationErrorPresentationPolicy.present(quota, hostedCatalog = false).message)
    }

    @Test
    fun `rate limit has safe wait copy and retry action`() {
        val presentation = OperationErrorPresentationPolicy.present(AppError.RateLimited(60_000))
        assertEquals("Please wait before retrying", presentation.title)
        assertEquals("Too many requests. Please wait a moment, then try again.", presentation.message)
        assertEquals(OperationErrorAction.RETRY, presentation.action)
        assertEquals("Try again", presentation.actionLabel)
    }

    @Test
    fun `missing task offers local retry without suggesting a cloud outage or plan purchase`() {
        val error = AppError.NotFound("This task isn't available or you don't have access to it.")
        val presentation = OperationErrorPresentationPolicy.present(error)

        assertEquals("Item unavailable", presentation.title)
        assertEquals(error.message, presentation.message)
        assertEquals(OperationErrorAction.RETRY, presentation.action)
        assertEquals("Try again", presentation.actionLabel)
    }

    @Test
    fun `plan limit offers plan navigation and preserves safe server detail`() {
        val presentation =
            OperationErrorPresentationPolicy.present(
                AppError.FeatureDenied(
                    message = "Free plans support up to 3 lists.",
                    feature = "max_lists",
                    billingState = "limited",
                ),
            )

        assertEquals("List limit reached", presentation.title)
        assertEquals("Free plans support up to 3 lists.", presentation.message)
        assertEquals(OperationErrorAction.VIEW_PLANS, presentation.action)
        assertEquals("View plans", presentation.actionLabel)
    }

    @Test
    fun `billing outage fails closed with a retry and canonical safe copy`() {
        val presentation =
            OperationErrorPresentationPolicy.present(
                AppError.FeatureDenied(
                    message = "internal upstream response",
                    feature = "workspace_access",
                    billingState = "unavailable",
                ),
            )

        assertEquals("Billing is temporarily unavailable", presentation.title)
        assertEquals("Your access could not be verified. Try again shortly.", presentation.message)
        assertEquals(OperationErrorAction.RETRY, presentation.action)
    }

    @Test
    fun `every known plan feature offers plan navigation`() {
        val expectedTitles =
            mapOf(
                "max_workspaces" to "Workspace limit reached",
                "max_boards" to "Board limit reached",
                "max_tasks" to "Task limit reached",
                "max_lists" to "List limit reached",
                "max_list_items" to "List item limit reached",
                "workspace_access" to "Personal plan required",
                "attachments" to "Attachments require Personal",
                "attachments.enabled" to "Attachments require Personal",
                "attachments.storage_bytes" to "Attachment storage limit reached",
                "ai_assistant" to "Kora requires Personal",
                "ai_credits" to "AI credits required",
                "integrations.microsoft_todo" to "Microsoft To Do requires Personal",
            )

        expectedTitles.forEach { (feature, expectedTitle) ->
            val presentation =
                FeatureDeniedPresentationPolicy.present(
                    AppError.FeatureDenied("Allowed server message", feature, "limited"),
                )
            assertEquals(expectedTitle, presentation.title)
            assertEquals("Allowed server message", presentation.message)
            assertEquals(OperationErrorAction.VIEW_PLANS, presentation.action)
        }
    }

    @Test
    fun `generic transient failures remain retryable`() {
        val presentation = OperationErrorPresentationPolicy.present(AppError.Network("Check your connection."))

        assertEquals(OperationErrorAction.RETRY, presentation.action)
        assertEquals("Check your connection.", presentation.message)
    }

    @Test
    fun `unknown billing state never exposes diagnostics or assumes an upgrade`() {
        val presentation =
            OperationErrorPresentationPolicy.present(
                AppError.FeatureDenied(
                    message = "provider response id 1234",
                    feature = "future_feature",
                    billingState = "future_state",
                ),
            )

        assertEquals("Action unavailable", presentation.title)
        assertEquals("This action could not be completed. Please try again.", presentation.message)
        assertEquals(OperationErrorAction.RETRY, presentation.action)
    }

    @Test
    fun `unknown feature never exposes server detail or assumes an upgrade`() {
        val presentation =
            OperationErrorPresentationPolicy.present(
                AppError.FeatureDenied(
                    message = "internal provider diagnostic",
                    feature = "future_feature",
                    billingState = "limited",
                ),
            )

        assertEquals("Action unavailable", presentation.title)
        assertEquals("This action could not be completed. Please try again.", presentation.message)
        assertEquals(OperationErrorAction.RETRY, presentation.action)
    }
}
