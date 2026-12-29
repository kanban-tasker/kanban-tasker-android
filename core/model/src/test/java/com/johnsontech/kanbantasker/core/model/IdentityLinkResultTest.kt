package com.johnsontech.kanbantasker.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class IdentityLinkResultTest {
    @Test
    fun `wire results preserve linked and already-linked outcomes`() {
        assertEquals(IdentityLinkResult.LINKED, IdentityLinkResult.fromWireValue("linked"))
        assertEquals(
            IdentityLinkResult.ALREADY_LINKED,
            IdentityLinkResult.fromWireValue("already_linked"),
        )
    }

    @Test
    fun `unknown wire result does not claim a successful new link`() {
        assertEquals(IdentityLinkResult.UNKNOWN, IdentityLinkResult.fromWireValue(null))
        assertEquals(IdentityLinkResult.UNKNOWN, IdentityLinkResult.fromWireValue("unexpected"))
    }
}
