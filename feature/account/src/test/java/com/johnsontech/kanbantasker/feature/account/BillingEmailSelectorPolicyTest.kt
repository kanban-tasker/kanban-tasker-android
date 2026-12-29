package com.johnsontech.kanbantasker.feature.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingEmailSelectorPolicyTest {
    @Test
    fun `verified emails are trimmed deduplicated and sorted case insensitively`() {
        val result =
            BillingEmailSelectorPolicy.create(
                listOf(" z@example.com ", "A@example.com", "a@EXAMPLE.com", ""),
                "A@example.com",
            )

        assertEquals(listOf("A@example.com", "z@example.com"), result.verifiedEmails)
        assertTrue(result.selectionVerified)
        assertFalse(result.isReadOnlySingleChoice)
    }

    @Test
    fun `legacy unverified address remains visible but unavailable`() {
        val result = BillingEmailSelectorPolicy.create(listOf("verified@example.com"), "legacy@example.com")

        assertEquals("legacy@example.com", result.selectedEmail)
        assertFalse(result.selectionVerified)
        assertFalse(result.isReadOnlySingleChoice)
    }

    @Test
    fun `single verified selection is read only`() {
        val result = BillingEmailSelectorPolicy.create(listOf("verified@example.com"), "VERIFIED@example.com")

        assertTrue(result.selectionVerified)
        assertTrue(result.isReadOnlySingleChoice)
    }
}
