package com.johnsontech.kanbantasker.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PriorityTest {
    @Test
    fun `critical parses case insensitively and ranks before high`() {
        assertEquals(Priority.CRITICAL, Priority.from("critical"))
        assertTrue(Priority.CRITICAL.rank < Priority.HIGH.rank)
    }

    @Test
    fun `critical and high both participate in high attention`() {
        assertTrue(Priority.CRITICAL.isHighAttention)
        assertTrue(Priority.HIGH.isHighAttention)
    }
}
