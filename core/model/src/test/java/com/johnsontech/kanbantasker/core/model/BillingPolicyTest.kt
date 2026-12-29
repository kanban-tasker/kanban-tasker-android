package com.johnsontech.kanbantasker.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingPolicyTest {
    @Test
    fun missingOrConflictingStatusCannotTurnOffCommerce() {
        val free = BillingStatus("test", "1", subscriptionStatus = "active")
        val off = free.copy(subscriptionStatus = "disabled")
        assertFalse(BillingOverview().unmetered)
        assertFalse(BillingOverview(status = free, billingEnabled = true).unmetered)
        assertFalse(BillingOverview(status = free, billingEnabled = false).consistentBilling)
        assertFalse(BillingOverview(status = off, billingEnabled = true).consistentBilling)
        assertTrue(BillingOverview(status = off, billingEnabled = false).unmetered)
        assertTrue(BillingOverview(status = off).unmetered)
    }
}
