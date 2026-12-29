package com.johnsontech.kanbantasker.feature.lists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListWindowRetentionTest {
    @Test fun `visible windows are pinned while only eight hidden windows are retained`() {
        val retention = ListWindowRetention()
        val retained = mutableSetOf<Int>()
        (1..100).forEach { next ->
            retained += next
            retained.removeAll(retention.visible(listOf(1, next)).toSet())
            assertEquals(true, 1 in retained)
            assertEquals(true, next in retained)
            assertEquals(true, retained.size <= 10)
        }
    }

    @Test fun `eviction retains scoped anchors until query reset or catalog removal`() {
        val retention = ListWindowRetention(0)
        retention.visible(listOf(1))
        assertEquals(listOf(1), retention.visible(listOf(2)))
        retention.remember(1, 40)
        assertEquals(40, retention.anchor(1))
        retention.retain(setOf(2))
        assertNull(retention.anchor(1))
        retention.remember(2, 80)
        retention.clear()
        assertNull(retention.anchor(2))
    }

    @Test fun `returning to a window updates its recent position`() {
        val retention = ListWindowRetention(1)
        retention.visible(listOf(1))
        retention.visible(listOf(2))
        retention.visible(listOf(1))
        assertEquals(listOf(2), retention.visible(listOf(3)))
    }
}
