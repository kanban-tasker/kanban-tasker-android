package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.model.AccountDeletionSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubscriptionManagementDestinationTest {
    @Test
    fun `apple subscriptions open Apple management`() {
        val destination = accountDeletionManagementDestination(summary(provider = "apple"))

        assertEquals("Manage Apple subscription", destination?.label)
        assertEquals("https://apps.apple.com/account/subscriptions", destination?.url)
    }

    @Test
    fun `play subscriptions open Google Play management`() {
        val destination = accountDeletionManagementDestination(summary(mode = "play_store"))

        assertEquals("Manage in Google Play", destination?.label)
        assertEquals("https://play.google.com/store/account/subscriptions", destination?.url)
    }

    @Test
    fun `web managed subscriptions do not invent a store destination`() {
        assertNull(accountDeletionManagementDestination(summary(provider = "stripe", mode = "web")))
    }

    private fun summary(
        provider: String? = null,
        mode: String? = null,
    ) = AccountDeletionSummary(
        canDelete = true,
        confirmationText = "DELETE",
        billingProvider = provider,
        billingManagementMode = mode,
        billingRequiresExternalSubscriptionManagement = true,
    )
}
