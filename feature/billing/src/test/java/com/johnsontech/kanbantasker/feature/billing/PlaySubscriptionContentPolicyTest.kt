package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.model.PlayProductType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaySubscriptionContentPolicyTest {
    @Test
    fun `active subscription purchase progress replaces the offer and fallback copy`() {
        val progress =
            BillingPurchaseProgress(
                productId = "personal_monthly",
                productType = PlayProductType.SUBSCRIPTION,
                stage = BillingPurchaseStage.CONFIRMING_ACCESS,
            )

        assertFalse(PlaySubscriptionContentPolicy.showOffer(progress))
    }

    @Test
    fun `offer and owned fallback return after purchase progress ends`() {
        assertTrue(PlaySubscriptionContentPolicy.showOffer(progress = null))
    }
}
