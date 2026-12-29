package com.johnsontech.kanbantasker.core.billing

import com.johnsontech.kanbantasker.core.model.PlayProductType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPurchaseStagingPolicyTest {
    @Test
    fun `completed local purchase is not staged again`() {
        assertFalse(
            PlayPurchaseStagingPolicy.shouldStage(
                productType = PlayProductType.SUBSCRIPTION,
                acknowledged = false,
                completedLocally = true,
            ),
        )
    }

    @Test
    fun `acknowledged subscription is not staged after process recreation`() {
        assertFalse(
            PlayPurchaseStagingPolicy.shouldStage(
                productType = PlayProductType.SUBSCRIPTION,
                acknowledged = true,
                completedLocally = false,
            ),
        )
    }

    @Test
    fun `explicit reconciliation stages an acknowledged subscription outside cooldown`() {
        assertTrue(
            PlayPurchaseStagingPolicy.shouldStage(
                productType = PlayProductType.SUBSCRIPTION,
                acknowledged = true,
                completedLocally = true,
                reconcileAcknowledgedSubscription = true,
            ),
        )
    }

    @Test
    fun `recent explicit reconciliation is not staged repeatedly`() {
        assertFalse(
            PlayPurchaseStagingPolicy.shouldStage(
                productType = PlayProductType.SUBSCRIPTION,
                acknowledged = true,
                completedLocally = true,
                reconcileAcknowledgedSubscription = true,
                reconciliationThrottled = true,
            ),
        )
    }

    @Test
    fun `new subscription and one-time purchase are staged`() {
        assertTrue(
            PlayPurchaseStagingPolicy.shouldStage(
                productType = PlayProductType.SUBSCRIPTION,
                acknowledged = false,
                completedLocally = false,
            ),
        )
        assertTrue(
            PlayPurchaseStagingPolicy.shouldStage(
                productType = PlayProductType.ONE_TIME,
                acknowledged = false,
                completedLocally = false,
            ),
        )
    }
}
