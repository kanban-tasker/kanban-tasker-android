package com.johnsontech.kanbantasker.core.billing

import com.android.billingclient.api.BillingClient
import com.johnsontech.kanbantasker.core.model.GooglePlayCatalog
import com.johnsontech.kanbantasker.core.model.GooglePlayCreditPack
import com.johnsontech.kanbantasker.core.model.GooglePlaySubscriptionProduct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayCatalogQueryPlannerTest {
    @Test
    fun `subscription and one-time products use separate homogeneous queries`() {
        val queries = PlayCatalogQueryPlanner.plan(catalog())

        assertEquals(2, queries.size)
        assertEquals(
            PlayCatalogQuery(BillingClient.ProductType.SUBS, listOf("personal_monthly")),
            queries[0],
        )
        assertEquals(
            PlayCatalogQuery(
                BillingClient.ProductType.INAPP,
                listOf("ai_credits_500", "ai_credits_1500"),
            ),
            queries[1],
        )
        assertTrue(queries.all { query -> query.productIds.isNotEmpty() })
    }

    @Test
    fun `duplicate one-time product ids are queried once`() {
        val duplicate = catalog().creditPacks.first()

        val queries = PlayCatalogQueryPlanner.plan(catalog().copy(creditPacks = catalog().creditPacks + duplicate))

        assertEquals(listOf("ai_credits_500", "ai_credits_1500"), queries[1].productIds)
    }

    @Test
    fun `Play details expire on session or account change and after the freshness window`() {
        val owner = PlayPurchaseSessionAuthority(11, 3L)
        val snapshot = PlayOfferSnapshot(owner, 100L, catalog(), emptyMap())

        assertTrue(snapshot.isCurrent(owner, 100L))
        assertTrue(snapshot.isCurrent(owner, 101L))
        assertFalse(snapshot.isCurrent(owner, 99L))
        assertFalse(snapshot.isCurrent(owner, 100L + 15 * 60 * 1000L))
        assertFalse(snapshot.isCurrent(owner.copy(sessionGeneration = 4L), 101L))
        assertFalse(snapshot.isCurrent(owner.copy(accountId = 12), 101L))
        assertFalse(snapshot.isCurrent(null, 101L))
    }

    private fun catalog(): GooglePlayCatalog =
        GooglePlayCatalog(
            packageName = "com.example.staging",
            subscription =
                GooglePlaySubscriptionProduct(
                    planCode = "personal",
                    productId = "personal_monthly",
                    basePlanId = "monthly",
                ),
            creditPacks =
                listOf(
                    GooglePlayCreditPack("credits_500", "ai_credits_500", 500),
                    GooglePlayCreditPack("credits_1500", "ai_credits_1500", 1_500),
                ),
        )
}
