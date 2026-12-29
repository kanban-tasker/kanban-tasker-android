package com.johnsontech.kanbantasker.ui

import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.BillingOverview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppAccessLossPolicyTest {
    @Test
    fun `startup cannot remain validating after losing a grant during discovery`() {
        assertEquals("Revoked", startupAccessLoss(AccessState.Denied("Revoked")))
        assertEquals("Offline", startupAccessLoss(AccessState.Unavailable("Offline")))
        assertEquals("Your access changed. Please try again.", startupAccessLoss(AccessState.Loading))
        assertNull(startupAccessLoss(AccessState.Granted(null)))
    }

    @Test
    fun `denied and unavailable access lock ready content`() {
        assertEquals("Subscription required", accessLossReason(AccessState.Denied("Subscription required")))
        assertEquals("Billing unavailable", accessLossReason(AccessState.Unavailable("Billing unavailable")))
    }

    @Test
    fun `loading and granted access do not create a background access-loss lock`() {
        assertNull(accessLossReason(AccessState.Loading))
        assertNull(accessLossReason(AccessState.Granted(null)))
        assertNull(accessLossReason(AccessState.Granted(BillingOverview())))
    }
}
