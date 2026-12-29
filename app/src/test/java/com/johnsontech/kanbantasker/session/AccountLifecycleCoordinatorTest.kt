package com.johnsontech.kanbantasker.session

import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.SessionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountLifecycleCoordinatorTest {
    @Test
    fun `account switch clears only the prior account scope`() {
        val decision = accountLifecycleDecision(7, authenticated(12))

        assertEquals(12, decision.nextTrackedAccount)
        assertEquals(7, decision.accountToClear)
        assertFalse(decision.clearEnvironment)
    }

    @Test
    fun `signed out startup clears unowned environment data`() {
        val decision = accountLifecycleDecision(null, SessionState.SignedOut)

        assertNull(decision.nextTrackedAccount)
        assertNull(decision.accountToClear)
        assertTrue(decision.clearEnvironment)
    }

    @Test
    fun `locked session preserves the account cache for transient recovery`() {
        val decision = accountLifecycleDecision(7, SessionState.Locked(null, "Network unavailable"))

        assertEquals(AccountLifecycleDecision(7), decision)
    }

    private fun authenticated(id: Int) =
        SessionState.Authenticated(
            AuthUser(id = id, displayName = "Android User", email = "android@example.test"),
        )
}
