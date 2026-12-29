package com.johnsontech.kanbantasker.core.billing

import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayBillingFailureMessagesTest {
    @Test
    fun `confirmed insufficient funds overrides generic debug message`() {
        val result =
            failure(
                subCode = BillingClient.OnPurchasesUpdatedSubResponseCode.PAYMENT_DECLINED_DUE_TO_INSUFFICIENT_FUNDS,
                debugMessage = "Billing unavailable",
            )

        assertEquals(
            "Your payment was declined due to insufficient funds. Choose another payment method in Google Play and try again.",
            PlayBillingFailureMessages.purchase(result),
        )
    }

    @Test
    fun `unspecified purchase rejection explains payment without claiming a service outage`() {
        val message = PlayBillingFailureMessages.purchase(failure(debugMessage = "Billing unavailable"))

        assertTrue(message.contains("declined or could not be completed"))
        assertTrue(message.contains("payment method and account"))
        assertFalse(message.contains("unavailable", ignoreCase = true))
        assertFalse(message.contains("insufficient funds"))
    }

    @Test
    fun `ineligible account is not called a declined payment`() {
        val result = failure(subCode = BillingClient.OnPurchasesUpdatedSubResponseCode.USER_INELIGIBLE)

        assertEquals(
            "Your Google Play account is not eligible for this purchase. Check your account in Google Play.",
            PlayBillingFailureMessages.purchase(result),
        )
    }

    @Test
    fun `unknown subcode still gives safe payment guidance`() {
        assertEquals(
            PlayBillingFailureMessages.purchase(failure()),
            PlayBillingFailureMessages.purchase(failure(subCode = 999)),
        )
    }

    @Test
    fun `service setup unavailable remains a device availability error`() {
        assertEquals(
            "Google Play Billing is unavailable on this device.",
            PlayBillingFailureMessages.service(failure()),
        )
    }

    @Test
    fun `purchase network failure is not misreported as a decline`() {
        val result = failure(code = BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE)

        assertEquals("Google Play is temporarily unavailable. Try again.", PlayBillingFailureMessages.purchase(result))
    }

    @Test
    fun `other existing provider error details remain bounded`() {
        val result = failure(code = BillingClient.BillingResponseCode.ERROR, debugMessage = "x".repeat(300))

        assertEquals("x".repeat(240), PlayBillingFailureMessages.purchase(result))
    }

    private fun failure(
        code: Int = BillingClient.BillingResponseCode.BILLING_UNAVAILABLE,
        subCode: Int = BillingClient.OnPurchasesUpdatedSubResponseCode.NO_APPLICABLE_SUB_RESPONSE_CODE,
        debugMessage: String = "",
    ): BillingResult =
        BillingResult
            .newBuilder()
            .setResponseCode(code)
            .setOnPurchasesUpdatedSubResponseCode(subCode)
            .setDebugMessage(debugMessage)
            .build()
}
