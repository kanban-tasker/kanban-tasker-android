package com.johnsontech.kanbantasker.core.billing

import com.johnsontech.kanbantasker.core.model.PlayProductType
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayPurchaseSelectionPolicyTest {
    @Test
    fun `selects only newest subscription purchase for each product`() {
        val selected =
            PlayPurchaseSelectionPolicy.select(
                listOf(
                    candidate("old", "personal_monthly", PlayProductType.SUBSCRIPTION, 10),
                    candidate("new", "personal_monthly", PlayProductType.SUBSCRIPTION, 20),
                ),
            )

        assertEquals(listOf("new"), selected)
    }

    @Test
    fun `keeps all one time purchases and newest subscription`() {
        val selected =
            PlayPurchaseSelectionPolicy.select(
                listOf(
                    candidate("sub-old", "personal_monthly", PlayProductType.SUBSCRIPTION, 1),
                    candidate("pack-one", "ai_credits_500", PlayProductType.ONE_TIME, 2),
                    candidate("sub-new", "personal_monthly", PlayProductType.SUBSCRIPTION, 3),
                    candidate("pack-two", "ai_credits_500", PlayProductType.ONE_TIME, 4),
                ),
            )

        assertEquals(listOf("pack-one", "sub-new", "pack-two"), selected)
    }

    private fun candidate(
        value: String,
        productId: String,
        productType: PlayProductType,
        time: Long,
    ) = PlayPurchaseSelectionCandidate(value, productId, productType, time)
}
