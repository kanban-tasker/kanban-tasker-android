package com.johnsontech.kanbantasker.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class EnvironmentConfigTest {
    @Test
    fun `portal return uses the account page without changing authentication callback`() {
        listOf(
            "staging" to "https://staging.kanbantasker.app/",
            "production" to "https://cloud.kanbantasker.app",
            "development" to "http://localhost:5173/",
        ).forEach { (name, web) ->
            val config = EnvironmentConfig(name, "https://api.example.test/", web, "test", "test", false)
            assertEquals("${web.trimEnd('/')}/account?billing_portal=return", config.billingPortalReturnUrl)
            assertEquals(
                if (name == "development") "kanbantasker-debug://mobile/callback" else "${web.trimEnd('/')}/mobile/callback",
                config.mobileCallbackUrl,
            )
        }
    }
}
