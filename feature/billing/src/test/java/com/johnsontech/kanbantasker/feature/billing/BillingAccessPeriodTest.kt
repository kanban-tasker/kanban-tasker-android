package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.InstantValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class BillingAccessPeriodTest {
    private val utc = ZoneId.of("UTC")
    private val status =
        BillingStatus(
            productCode = "kanban_tasker",
            accountId = "ordinary-account",
            planCode = "personal_monthly",
            subscriptionStatus = "active",
            currentPeriodEnd = InstantValue(Instant.parse("2026-09-01T00:00:00Z")),
            accessExpiresAt = InstantValue(Instant.parse("2027-03-02T12:00:00Z")),
        )

    @Test
    fun `complimentary source and mode use grant expiration rather than subscription period`() {
        val cases =
            listOf(
                status.copy(accessSource = "complimentary", accessGrantType = "store_review"),
                status.copy(managementMode = " Complimentary "),
                status.copy(accessSource = " COMPLIMENTARY ", accessGrantType = "support"),
                status.copy(accessSource = "provider_subscription", managementMode = "complimentary", cancelAtPeriodEnd = true),
            )
        for (candidate in cases) {
            val period = BillingPresentationPolicy.period(candidate, utc)
            assertEquals("Through Mar 2, 2027", period?.period)
            assertEquals("Complimentary access ends Mar 2, 2027.", period?.renewal)
            assertFalse(candidate.hasProviderSubscription)
            assertNull(BillingManagementPolicy.presentation(candidate).actionLabel)
            assertFalse(BillingManagementPolicy.canPurchase(candidate, isOneTime = false))
            assertTrue(BillingManagementPolicy.canPurchase(candidate, isOneTime = true))
        }
    }

    @Test
    fun `undated grant does not invent expiration from historical provider period`() {
        val candidate = status.copy(accessSource = "complimentary", accessExpiresAt = null)
        val period = BillingPresentationPolicy.period(candidate, utc)
        assertNull(period?.period)
        assertEquals("Complimentary access.", period?.renewal)
    }

    @Test
    fun `unknown missing and Free source never infer renewal or cancellation from active status`() {
        for (source in listOf(null, "", "unknown", "free")) {
            for (cancel in listOf(false, true)) {
                val candidate = status.copy(accessSource = source, provider = "stripe", cancelAtPeriodEnd = cancel)
                assertNull(BillingPresentationPolicy.period(candidate, utc)?.renewal)
            }
        }
    }

    @Test
    fun `explicit provider subscriptions retain active trial and cancellation messages`() {
        for (provider in listOf("stripe", "apple", "google_play")) {
            for (state in listOf("active", "trialing")) {
                val candidate = status.copy(accessSource = " Provider-Subscription ", provider = provider, subscriptionStatus = state)
                assertEquals("Renews on Sep 1, 2026 unless canceled.", BillingPresentationPolicy.period(candidate, utc)?.renewal)
                assertEquals(
                    "Cancels at the end of the period on Sep 1, 2026.",
                    BillingPresentationPolicy.period(candidate.copy(cancelAtPeriodEnd = true), utc)?.renewal,
                )
            }
        }
    }

    @Test
    fun `inactive and undated provider access never invent renewal`() {
        for (state in listOf("inactive", "canceled", "past_due", "unpaid", "paused")) {
            assertNull(
                BillingPresentationPolicy
                    .period(
                        status.copy(accessSource = "provider_subscription", subscriptionStatus = state),
                        utc,
                    )?.renewal,
            )
        }
        val undated = status.copy(accessSource = "provider_subscription", currentPeriodEnd = null)
        assertNull(BillingPresentationPolicy.period(undated, utc)?.renewal)
        assertEquals(
            "Cancels at the end of the current period.",
            BillingPresentationPolicy.period(undated.copy(cancelAtPeriodEnd = true), utc)?.renewal,
        )
    }

    @Test
    fun `grant expiration uses requested timezone without changing source timestamp`() {
        val expiry = InstantValue(Instant.parse("2027-03-02T00:00:00Z"))
        val candidate = status.copy(accessSource = "complimentary", accessExpiresAt = expiry)
        assertEquals(
            "Complimentary access ends Mar 1, 2027.",
            BillingPresentationPolicy.period(candidate, ZoneId.of("America/New_York"))?.renewal,
        )
        assertEquals(
            "Complimentary access ends Mar 2, 2027.",
            BillingPresentationPolicy.period(candidate, ZoneId.of("Asia/Tokyo"))?.renewal,
        )
        assertEquals(expiry, candidate.accessExpiresAt)
    }

    @Test
    fun `actual current subscription presentation uses complimentary policy`() {
        val candidate = status.copy(accessSource = "complimentary", accessExpiresAt = null)
        val current = BillingPresentationPolicy.currentSubscription(BillingOverview(status = candidate))
        assertEquals("Personal", current.planName)
        assertEquals("Complimentary access.", current.renewal)
        assertNull(BillingPresentationPolicy.period(null, utc))
    }
}
