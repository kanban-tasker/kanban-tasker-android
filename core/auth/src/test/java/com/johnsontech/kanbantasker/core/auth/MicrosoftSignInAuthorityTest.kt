package com.johnsontech.kanbantasker.core.auth

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MicrosoftSignInAuthorityTest {
    private val stagingTenant = "42f518af-7585-4cfb-9b1c-bb9a60cef917"

    @Test
    fun `independent client honors explicit single tenant and common choices`() {
        val operator = "22222222-2222-2222-2222-222222222222"
        assertEquals(
            MicrosoftSignInAuthority("AzureADMyOrg", operator),
            MicrosoftSignInAuthority.from(environment("community", operator)),
        )
        assertEquals(
            MicrosoftSignInAuthority("AzureADandPersonalMicrosoftAccount", "common"),
            MicrosoftSignInAuthority.from(environment("community")),
        )
    }

    @Test
    fun `staging uses its tenant-only authority`() {
        assertEquals(
            MicrosoftSignInAuthority("AzureADMyOrg", stagingTenant),
            MicrosoftSignInAuthority.from(environment("staging", stagingTenant)),
        )
    }

    @Test
    fun `production and development retain organizational and personal sign-in`() {
        listOf("production", "development").forEach { name ->
            assertEquals(
                MicrosoftSignInAuthority("AzureADandPersonalMicrosoftAccount", "common"),
                MicrosoftSignInAuthority.from(environment(name)),
            )
        }
    }

    @Test
    fun `missing or malformed staging tenant fails closed without echoing input`() {
        listOf("", " ", "common", "organizations", "not-a-tenant", "$stagingTenant/extra").forEach { tenant ->
            val failure =
                assertThrows(IllegalStateException::class.java) {
                    MicrosoftSignInAuthority.from(environment("staging", tenant))
                }
            assertEquals(
                if (tenant.isBlank()) {
                    "Microsoft staging sign-in requires a tenant ID."
                } else {
                    "Microsoft sign-in tenant ID is invalid."
                },
                failure.message,
            )
        }
    }

    private fun environment(
        name: String,
        tenantId: String = "",
    ) = EnvironmentConfig(
        name = name,
        apiBaseUrl = "https://example.invalid/",
        webBaseUrl = "https://example.invalid/",
        applicationId = "test.app",
        versionName = "test",
        playBillingEnabled = false,
        entraTenantId = tenantId,
    )
}
