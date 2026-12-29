package com.johnsontech.kanbantasker.store

import com.johnsontech.kanbantasker.feature.billing.BillingManagementPolicy
import com.johnsontech.kanbantasker.feature.billing.BillingPresentationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class StoreScreenshotBillingAuthorityTest {
    @Test
    fun `billing preview models an actual provider subscription rather than unknown access`() {
        val status = requireNotNull(StoreScreenshotFixtures.billingOverview.status)
        assertEquals("provider_subscription", status.accessSource)
        assertEquals(status.currentPeriodEnd, status.accessExpiresAt)
        assertEquals("Manage in Google Play", BillingManagementPolicy.presentation(status).actionLabel)
        val period = BillingPresentationPolicy.period(status, ZoneId.of("UTC"))
        assertTrue(period?.renewal.orEmpty().startsWith("Renews on "))
    }
}
