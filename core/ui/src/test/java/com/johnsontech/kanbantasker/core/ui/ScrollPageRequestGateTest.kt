package com.johnsontech.kanbantasker.core.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollPageRequestGateTest {
    @Test fun `recomposition and failed page cannot repeat the same request`() {
        val gate = ScrollPageRequestGate()
        assertTrue(gate.claim("query:first", true))
        assertFalse(gate.claim("query:first", true))
        assertFalse(gate.claim("query:first", false))
        assertFalse(gate.claim("query:first", true))
    }

    @Test fun `loading error cooldown or invalidation never consumes an eligible page`() {
        val gate = ScrollPageRequestGate()
        assertFalse(gate.claim("cursor", false))
        assertTrue(gate.claim("cursor", true))
        assertFalse(gate.claim("cursor", true))
    }

    @Test fun `different query revision or continuation can advance once`() {
        val gate = ScrollPageRequestGate()
        assertTrue(gate.claim("owner1:query1:revision1:cursor1", true))
        assertTrue(gate.claim("owner1:query1:revision1:cursor2", true))
        assertTrue(gate.claim("owner2:query1:revision2:cursor1", true))
    }

    @Test fun `empty scope transition permits a new owned collection with colliding row identifiers`() {
        val gate = ScrollPageRequestGate()
        assertTrue(gate.claim("query:50:last1", true))
        assertFalse(gate.claim("query:0:none", false))
        assertTrue(gate.claim("query:50:last1", true))
    }
}
