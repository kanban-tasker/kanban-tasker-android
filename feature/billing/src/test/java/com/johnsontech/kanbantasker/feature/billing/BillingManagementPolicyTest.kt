package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.InstantValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class BillingManagementPolicyTest {
    @Test
    fun `native providers use their store destinations`() {
        val play = status(provider = "google_play", mode = "play_store")
        val apple = status(provider = "apple", mode = "app_store")

        assertEquals(
            BillingManagementDestination.ExternalUrl(
                "https://play.google.com/store/account/subscriptions?package=com.example.app",
            ),
            BillingManagementPolicy.destination(play, "com.example.app"),
        )
        assertEquals(
            BillingManagementDestination.ExternalUrl("https://apps.apple.com/account/subscriptions"),
            BillingManagementPolicy.destination(apple, "com.example.app"),
        )
    }

    @Test
    fun `web provider uses backend and missing authority fails purchase closed`() {
        assertEquals(
            BillingManagementDestination.BackendPortal,
            BillingManagementPolicy.destination(status("stripe", "web"), "com.example.app"),
        )
        assertFalse(BillingManagementPolicy.canPurchase(null, isOneTime = true))
        assertFalse(BillingManagementPolicy.canPurchase(status("apple", "app_store"), isOneTime = false))
        assertTrue(BillingManagementPolicy.canPurchase(status("apple", "app_store"), isOneTime = true))
    }

    @Test
    fun `presentation identifies the web Apple and Google Play management owners`() {
        assertEquals(
            BillingManagementPresentation(
                label = "Managed on the web.",
                actionLabel = "Manage on web",
            ),
            BillingManagementPolicy.presentation(status(provider = "stripe", mode = "web")),
        )
        assertEquals(
            BillingManagementPresentation(
                label = "Managed by the App Store.",
                actionLabel = "Manage in App Store",
            ),
            BillingManagementPolicy.presentation(status(provider = "apple", mode = "app_store")),
        )
        assertEquals(
            BillingManagementPresentation(
                label = "Managed by Google Play.",
                actionLabel = "Manage in Google Play",
            ),
            BillingManagementPolicy.presentation(status(provider = "google_play", mode = "play_store")),
        )
    }

    @Test
    fun `portal management mode maps to web even without a provider`() {
        val portalStatus = status(provider = null, mode = "portal")

        assertEquals(
            BillingManagementPresentation(
                label = "Managed on the web.",
                actionLabel = "Manage on web",
            ),
            BillingManagementPolicy.presentation(portalStatus),
        )
        assertEquals(
            BillingManagementDestination.BackendPortal,
            BillingManagementPolicy.destination(portalStatus, "com.example.app"),
        )
    }

    @Test
    fun `complimentary and free access do not offer an external management action`() {
        val complimentary =
            status(
                provider = null,
                mode = "complimentary",
            ).copy(
                accessSource = "complimentary",
                accessGrantType = "store_review",
                accessExpiresAt = InstantValue(Instant.parse("2027-01-31T12:00:00Z")),
            )
        val free =
            status(
                provider = null,
                mode = null,
            ).copy(
                planCode = "free",
                subscriptionStatus = "inactive",
            )

        val complimentaryPresentation = BillingManagementPolicy.presentation(complimentary)
        assertEquals(
            "Personal plan — complimentary review access through Jan 31, 2027. " +
                "No payment method or provider subscription is attached to this access.",
            complimentaryPresentation.label,
        )
        assertNull(complimentaryPresentation.actionLabel)
        assertEquals(
            BillingManagementDestination.Unavailable,
            BillingManagementPolicy.destination(complimentary, "com.example.app"),
        )

        val freePresentation = BillingManagementPolicy.presentation(free)
        assertEquals("No external subscription management is required.", freePresentation.label)
        assertNull(freePresentation.actionLabel)
        assertEquals(
            BillingManagementDestination.Unavailable,
            BillingManagementPolicy.destination(free, "com.example.app"),
        )
    }

    private fun status(
        provider: String?,
        mode: String?,
    ) = BillingStatus(
        productCode = "kanban_tasker",
        accountId = "account",
        planCode = "personal_monthly",
        subscriptionStatus = "active",
        provider = provider,
        managementMode = mode,
    )
}
