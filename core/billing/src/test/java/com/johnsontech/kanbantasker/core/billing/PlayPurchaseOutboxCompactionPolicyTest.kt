package com.johnsontech.kanbantasker.core.billing

import com.johnsontech.kanbantasker.core.model.PlayProductType
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayPurchaseOutboxCompactionPolicyTest {
    @Test
    fun `recovery keeps only newest reconciliation record per subscription scope`() {
        val result =
            PlayPurchaseOutboxCompactionPolicy.compactReconciliationSubscriptions(
                listOf(
                    subscription("old", accountId = 1, reconciliationOnly = true, createdAt = 1),
                    subscription("new", accountId = 1, reconciliationOnly = true, createdAt = 2),
                    subscription("fresh", accountId = 1, reconciliationOnly = false, createdAt = 3),
                    subscription("other-account", accountId = 2, reconciliationOnly = true, createdAt = 1),
                    oneTime("credit-pack"),
                ),
            )

        assertEquals(listOf("new", "fresh", "other-account", "credit-pack"), result.map { it.purchaseToken })
    }

    @Test
    fun `replaces only older reconciliation records in the same subscription scope`() {
        val replacement = subscription("new", accountId = 1, reconciliationOnly = true)
        val result =
            PlayPurchaseOutboxCompactionPolicy.replaceReconciliationSubscription(
                values =
                    listOf(
                        subscription("old", accountId = 1, reconciliationOnly = true),
                        subscription("fresh", accountId = 1, reconciliationOnly = false),
                        subscription("other-account", accountId = 2, reconciliationOnly = true),
                        oneTime("credit-pack"),
                    ),
                entry = replacement,
            )

        assertEquals(listOf("fresh", "other-account", "credit-pack", "new"), result.map { it.purchaseToken })
    }

    @Test
    fun `does not duplicate an existing newest reconciliation record`() {
        val existing = subscription("new", accountId = 1, reconciliationOnly = true)

        val result =
            PlayPurchaseOutboxCompactionPolicy.replaceReconciliationSubscription(
                values = listOf(subscription("old", accountId = 1, reconciliationOnly = true), existing),
                entry = existing,
            )

        assertEquals(listOf("new"), result.map { it.purchaseToken })
    }

    private fun subscription(
        token: String,
        accountId: Int,
        reconciliationOnly: Boolean,
        createdAt: Long = 1,
    ) = PendingPlayPurchase(
        environment = "staging",
        accountId = accountId,
        purchaseToken = token,
        productId = "personal_monthly",
        productType = PlayProductType.SUBSCRIPTION,
        createdAtEpochMillis = createdAt,
        reconciliationOnly = reconciliationOnly,
    )

    private fun oneTime(token: String) =
        PendingPlayPurchase(
            environment = "staging",
            accountId = 1,
            purchaseToken = token,
            productId = "ai_credits_500",
            productType = PlayProductType.ONE_TIME,
            createdAtEpochMillis = 1,
        )
}
