package com.johnsontech.kanbantasker.feature.boards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardTaskSummaryAccessibilityTest {
    @Test fun `summary cards preserve column before and after move actions with the actual card identity`() {
        val task = windowSummary(53)
        val opened = mutableListOf<Int>()
        val actions = summaryMoveAccessibilityActions(task) { opened.add(it.id) }
        assertEquals(listOf("Move to column", "Move before another task", "Move after another task"), actions.map { it.label })
        actions.forEach { assertTrue(it.action()) }
        assertEquals(listOf(53, 53, 53), opened)
    }
}
