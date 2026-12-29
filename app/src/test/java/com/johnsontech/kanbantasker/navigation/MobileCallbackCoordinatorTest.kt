package com.johnsontech.kanbantasker.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MobileCallbackCoordinatorTest {
    @Test
    fun todoResultsRefreshTheIntegrationWithoutChangingAppleState() {
        val coordinator = coordinator()
        listOf(null, "connect_failed").forEach { errorCode ->
            val result = callback(MobileCallbackFlow.MicrosoftTodo, errorCode = errorCode)
            coordinator.handle(result)
            assertEquals(result, coordinator.callbacks.value)
            assertNull(coordinator.appleDeletionGrant.value)
            coordinator.consumeCallback()
            assertNull(coordinator.callbacks.value)
        }
    }

    @Test
    fun successfulAppleLinkIsHandedOffWithoutConstructingAnAccountScreen() {
        val results = mutableListOf<String?>()
        val coordinator =
            MobileCallbackCoordinator(
                onLoginFailure = {},
                onAccountLinkSuccess = results::add,
                onAccountFailure = { _, _ -> },
            )

        coordinator.handle(callback(MobileCallbackFlow.Link, result = "linked"))

        assertEquals(listOf("linked"), results)
        assertEquals(MobileCallbackFlow.Link, coordinator.callbacks.value?.flow)
    }

    @Test
    fun successfulAppleLinkPreservesAnAlreadyLinkedResult() {
        val results = mutableListOf<String?>()
        val coordinator =
            MobileCallbackCoordinator(
                onLoginFailure = {},
                onAccountLinkSuccess = results::add,
                onAccountFailure = { _, _ -> },
            )

        coordinator.handle(callback(MobileCallbackFlow.Link, result = "already_linked"))

        assertEquals(listOf("already_linked"), results)
    }

    @Test
    fun deletionGrantRemainsAvailableUntilTheConfirmedFlowClearsIt() {
        val coordinator = coordinator()

        coordinator.handle(callback(MobileCallbackFlow.ReauthorizeDelete, appleGrant = "opaque-grant"))

        assertEquals("opaque-grant", coordinator.appleDeletionGrant.value)
        assertEquals("opaque-grant", coordinator.appleDeletionGrant.value)
        coordinator.clearAppleDeletionGrant()
        assertNull(coordinator.appleDeletionGrant.value)
    }

    @Test
    fun failedReauthorizationClearsAnOlderGrantAndReportsSafeFailure() {
        val accountFailures = mutableListOf<String>()
        val coordinator = coordinator(accountFailures = accountFailures)
        coordinator.handle(callback(MobileCallbackFlow.ReauthorizeDelete, appleGrant = "older-grant"))

        coordinator.handle(
            callback(
                MobileCallbackFlow.ReauthorizeDelete,
                errorCode = "apple_deletion_reauthorization_failed",
            ),
        )

        assertNull(coordinator.appleDeletionGrant.value)
        assertEquals(
            listOf("Apple reauthorization could not be completed. Sign in with Apple again."),
            accountFailures,
        )
    }

    @Test
    fun loginErrorUsesAppOwnedMessageInsteadOfCallbackText() {
        val loginFailures = mutableListOf<String>()
        val coordinator = coordinator(loginFailures = loginFailures)

        coordinator.handle(callback(MobileCallbackFlow.Login, errorCode = "environment_access_denied"))

        assertEquals(
            listOf("This account does not have access to this Kanban environment."),
            loginFailures,
        )
    }

    @Test
    fun identityLinkConflictUsesTheSameActionableAccountMessage() {
        val accountFailures = mutableListOf<String>()
        val coordinator = coordinator(accountFailures = accountFailures)

        coordinator.handle(callback(MobileCallbackFlow.Link, errorCode = "identity_link_conflict"))

        assertEquals(
            listOf(
                "That sign-in method is already linked to another Kanban account. " +
                    "Sign in with that account, or unlink it there before linking it here.",
            ),
            accountFailures,
        )
    }

    @Test
    fun accountLinkRequiredUsesExplicitLinkingGuidance() {
        val accountFailures = mutableListOf<String>()
        val coordinator = coordinator(accountFailures = accountFailures)

        coordinator.handle(callback(MobileCallbackFlow.Link, errorCode = "account_link_required"))

        assertEquals(
            listOf(
                "An account already uses this email. " +
                    "Sign in with Microsoft or Apple, then link Google in Account settings.",
            ),
            accountFailures,
        )
    }

    private fun coordinator(
        loginFailures: MutableList<String> = mutableListOf(),
        accountFailures: MutableList<String> = mutableListOf(),
    ): MobileCallbackCoordinator =
        MobileCallbackCoordinator(
            onLoginFailure = loginFailures::add,
            onAccountLinkSuccess = {},
            onAccountFailure = { _, message -> accountFailures.add(message) },
        )

    private fun callback(
        flow: MobileCallbackFlow,
        appleGrant: String? = null,
        errorCode: String? = null,
        result: String? = null,
    ): MobileCallback =
        MobileCallback(
            flow = flow,
            appleGrant = appleGrant,
            linked = null,
            result = result,
            errorCode = errorCode,
        )
}
