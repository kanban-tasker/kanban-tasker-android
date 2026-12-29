package com.johnsontech.kanbantasker.core.billing

import com.android.billingclient.api.BillingClient
import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.model.AiAvailability
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewPlayPurchaseRegionPolicyTest {
    @Test
    fun `subscription initiation does not need Kora availability`() =
        runTest {
            val availability = AiAvailabilityRepository { error("Must not check a subscription") }
            assertNull(newPlayPurchaseRegionDenial(BillingClient.ProductType.SUBS, availability))
        }

    @Test
    fun `pack initiation evaluates each current network decision`() =
        runTest {
            var decision = AiAvailability(false, "ai_region_unsupported", "test")
            val availability = AiAvailabilityRepository { decision }
            assertEquals(decision.message, newPlayPurchaseRegionDenial(BillingClient.ProductType.INAPP, availability))
            decision = AiAvailability(true, null, "test")
            assertNull(newPlayPurchaseRegionDenial(BillingClient.ProductType.INAPP, availability))
        }
}
