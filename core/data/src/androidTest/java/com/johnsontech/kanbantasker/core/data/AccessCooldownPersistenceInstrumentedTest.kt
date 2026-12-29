package com.johnsontech.kanbantasker.core.data

import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class AccessCooldownPersistenceInstrumentedTest {
    @Test
    fun restartRestoresOnlyTheMatchingAccountAndBackendDeadline() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val environment = EnvironmentConfig("acceptance-${UUID.randomUUID()}", "http://localhost:5002", "", "test", "test", false)
            val store = PreferencesAccessCooldownStore(context, environment)
            AccessRefreshCooldown(store).recordFreshResponse(7, AppError.RateLimited(60_000))

            val restarted = AccessRefreshCooldown(PreferencesAccessCooldownStore(context, environment))
            val remaining = checkNotNull(restarted.remaining(7)).retryAfterMillis
            assertTrue(remaining in 1..60_000L)
            assertNull(restarted.remaining(8))
            val otherBackend = PreferencesAccessCooldownStore(context, environment.copy(apiBaseUrl = "http://localhost:5003"))
            assertNull(AccessRefreshCooldown(otherBackend).remaining(7))
            store.write(7, System.currentTimeMillis() - 1)
            assertNull(AccessRefreshCooldown(PreferencesAccessCooldownStore(context, environment)).remaining(7))
        }
}
