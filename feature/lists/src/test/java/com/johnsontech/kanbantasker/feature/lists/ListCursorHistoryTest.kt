package com.johnsontech.kanbantasker.feature.lists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListCursorHistoryTest {
    @Test fun `recent multi-token repeats are rejected`() {
        val history = ListCursorHistory()
        (1..5).forEach { history.add("cursor-$it") }

        assertTrue("cursor-1" in history)
    }

    @Test fun `cycles larger than retained history are eventually rejected with bounded memory`() {
        val history = ListCursorHistory()
        var rejected = false
        for (index in 0 until 5_000) {
            val cursor = "cursor-${index % 600}"
            if (cursor in history) {
                rejected = true
                break
            }
            history.add(cursor)
            assertTrue(history.size <= ListPagingLimits.ROWS_PER_WINDOW)
        }

        assertTrue(rejected)
    }

    @Test fun `long acyclic traversals remain available without growing memory`() {
        val history = ListCursorHistory()
        (1..10_000).forEach {
            val cursor = "cursor-$it"
            assertFalse(cursor in history)
            history.add(cursor)
        }

        assertEquals(ListPagingLimits.ROWS_PER_WINDOW, history.size)
    }

    @Test fun `reset permits cursor reuse in another authorized traversal`() {
        val history = ListCursorHistory()
        history.add("cursor")

        history.clear()

        assertFalse("cursor" in history)
        assertEquals(0, history.size)
    }
}
