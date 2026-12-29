package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.BillingOverview
import kotlinx.serialization.SerializationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class BillingNetworkContractTest {
    @Test
    fun `startup access requires both authority fields`() {
        val response = """{"workspaceAccess":true,"billingEnabled":true}"""
        assertEquals(StartupAccessWire(true, true), NetworkJson.decodeFromString<StartupAccessWire>(response))
        listOf("""{"workspaceAccess":true}""", """{"billingEnabled":true}""", """{"workspaceAccess":null,"billingEnabled":true}""")
            .forEach { body ->
                assertThrows(SerializationException::class.java) { NetworkJson.decodeFromString<StartupAccessWire>(body) }
            }
    }

    @Test
    fun `billing overview tolerates nullable provider catalog maps`() {
        val overview =
            NetworkJson.decodeFromString<BillingOverview>(
                """
                {
                  "plans": [{
                    "planCode": "personal_monthly",
                    "displayName": "Personal",
                    "description": null,
                    "billingInterval": "month",
                    "currency": "usd",
                    "unitAmount": 799,
                    "features": null,
                    "entitlements": null,
                    "checkoutAvailable": false,
                    "checkoutUnavailableReason": "managed_by_google_play"
                  }],
                  "status": {
                    "productCode": "kanban_tasker",
                    "accountId": "23",
                    "planCode": "personal_monthly",
                    "subscriptionStatus": "active",
                    "currentPeriodStart": "2026-08-01T12:00:00Z",
                    "currentPeriodEnd": "2026-09-01T12:00:00Z",
                    "cancelAtPeriodEnd": false,
                    "provider": "google_play",
                    "managementMode": "play_store",
                    "managementMessage": "Managed by Google Play."
                  },
                  "entitlements": {
                    "productCode": "kanban_tasker",
                    "accountId": "23",
                    "planCode": "personal_monthly",
                    "subscriptionStatus": "active",
                    "features": { "cloud_sync": true }
                  },
                  "usageSummary": null,
                  "storageUsage": null,
                  "aiCredits": null
                }
                """.trimIndent(),
            )

        assertEquals("google_play", overview.status?.provider)
        assertEquals("play_store", overview.status?.managementMode)
        assertEquals(
            "2026-08-01T12:00:00Z",
            overview.status
                ?.currentPeriodStart
                ?.value
                .toString(),
        )
        assertEquals(emptyMap<String, Any>(), overview.plans.single().features)
    }

    @Test
    fun `billing overview decodes complimentary access authority`() {
        val overview =
            NetworkJson.decodeFromString<BillingOverview>(
                """
                {"status": {
                  "productCode": "kanban_tasker",
                  "accountId": "24",
                  "planCode": "personal_monthly",
                  "subscriptionStatus": "active",
                  "provider": null,
                  "accessSource": "complimentary",
                  "accessGrantType": "store_review",
                  "accessExpiresAt": "2027-01-31T00:47:11.159Z",
                  "managementMode": "complimentary"
                }}
                """.trimIndent(),
            )

        assertEquals("complimentary", overview.status?.accessSource)
        assertEquals("store_review", overview.status?.accessGrantType)
        assertEquals("2027-01-31T00:47:11.159Z", overview.status?.accessExpiresAt.toString())
        assertEquals("complimentary", overview.status?.managementMode)
        assertNull(overview.status?.provider)
        assertNull(overview.status?.currentPeriodStart)
    }

    @Test
    fun `billing overview decodes included credit rollover and keeps legacy defaults`() {
        val rollover =
            NetworkJson.decodeFromString<BillingOverview>(
                """
                {"aiCredits": {
                  "aiEnabled": true,
                  "monthlyIncludedAmount": 250,
                  "monthlyIncludedRemaining": 250,
                  "purchasedRemaining": 4000,
                  "totalRemaining": 4350,
                  "refreshesAt": "2026-09-11T12:00:00Z",
                  "currentPeriodIncludedGranted": 250,
                  "rolledOverIncludedRemaining": 100,
                  "totalIncludedRemaining": 350,
                  "nextIncludedGrantAt": "2026-09-11T12:00:00Z",
                  "rolloverEnabled": true
                }}
                """.trimIndent(),
            )
        val legacy =
            NetworkJson.decodeFromString<BillingOverview>(
                """{"aiCredits":{"monthlyIncludedAmount":250,"monthlyIncludedRemaining":125}}""",
            )

        assertEquals(250, rollover.aiCredits?.currentPeriodIncludedGranted)
        assertEquals(100, rollover.aiCredits?.rolledOverIncludedRemaining)
        assertEquals(350, rollover.aiCredits?.totalIncludedRemaining)
        assertEquals("2026-09-11T12:00:00Z", rollover.aiCredits?.nextIncludedGrantAt.toString())
        assertEquals(true, rollover.aiCredits?.rolloverEnabled)
        assertEquals(0, legacy.aiCredits?.currentPeriodIncludedGranted)
        assertEquals(0, legacy.aiCredits?.rolledOverIncludedRemaining)
        assertEquals(false, legacy.aiCredits?.rolloverEnabled)
    }
}
