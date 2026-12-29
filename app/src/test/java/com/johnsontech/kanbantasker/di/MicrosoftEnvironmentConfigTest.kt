package com.johnsontech.kanbantasker.di

import com.johnsontech.kanbantasker.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MicrosoftEnvironmentConfigTest {
    @Test
    fun `generated environment preserves Microsoft registration and selects its audience`() {
        val environment = AppModule.environment()
        assertEquals(BuildConfig.ENTRA_CLIENT_ID, environment.entraClientId)
        assertEquals(BuildConfig.ENTRA_REDIRECT_URI, environment.entraRedirectUri)
        assertEquals(
            when {
                BuildConfig.ENVIRONMENT == "staging" -> "42f518af-7585-4cfb-9b1c-bb9a60cef917"
                BuildConfig.ENVIRONMENT == "community" && !BuildConfig.SERVER_OIDC -> BuildConfig.ENTRA_TENANT_ID
                else -> ""
            },
            environment.entraTenantId,
        )
        if (BuildConfig.ENVIRONMENT == "community" && environment.entraClientId.isNotEmpty()) {
            assertTrue(!BuildConfig.SERVER_OIDC)
            assertTrue(environment.entraScopes.single().startsWith("api://"))
            assertTrue(environment.entraRedirectUri.startsWith("msauth://${environment.applicationId}/"))
        }
    }
}
