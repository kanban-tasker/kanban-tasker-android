package com.johnsontech.kanbantasker.core.database

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class CacheScopeTest {
    @Test
    fun `account-wide documents use the reserved global workspace key`() {
        val scope = CacheScope(environment = "staging", accountId = "account-1")

        assertEquals(CacheScope.GLOBAL_WORKSPACE_KEY, scope.workspaceKey)
    }

    @Test
    fun `workspace documents retain their workspace key and authority scope`() {
        val first = CacheScope(environment = "staging", accountId = "account-1", workspaceId = 42)
        val otherAccount = first.copy(accountId = "account-2")
        val otherEnvironment = first.copy(environment = "production")

        assertEquals(42, first.workspaceKey)
        assertNotEquals(first, otherAccount)
        assertNotEquals(first, otherEnvironment)
    }
}
