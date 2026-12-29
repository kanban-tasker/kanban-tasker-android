package com.johnsontech.kanbantasker.feature.boards

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ColumnReorderPlannerTest {
    @Test
    fun `retained interior window preserves unseen prefix and suffix across permutations`() {
        val catalog = (1..1000).toList()
        val retained = catalog.subList(200, 300)
        repeat(100) { seed ->
            val desired = retained.shuffled(Random(seed))
            val commands = requireNotNull(ColumnReorderPlanner.plan(retained, desired))
            val actual = catalog.toMutableList()
            commands.forEach { command ->
                actual.remove(command.columnId)
                val before = command.beforeColumnId?.let(actual::indexOf)
                val after = command.afterColumnId?.let(actual::indexOf)
                if (before != null && after != null) assertEquals(after + 1, before)
                val index = before ?: requireNotNull(after) + 1
                actual.add(index, command.columnId)
            }
            assertEquals(catalog.take(200) + desired + catalog.drop(300), actual)
            assertTrue(commands.size <= 100)
        }
    }

    @Test
    fun `unchanged order has no write and invalid or oversized catalogs are refused`() {
        assertEquals(emptyList<Any>(), ColumnReorderPlanner.plan(listOf(4), listOf(4)))
        assertNull(ColumnReorderPlanner.plan(emptyList(), emptyList()))
        assertNull(ColumnReorderPlanner.plan(listOf(1, 1), listOf(1, 1)))
        assertNull(ColumnReorderPlanner.plan(listOf(0, 1), listOf(1, 0)))
        assertNull(ColumnReorderPlanner.plan(listOf(1, 2), listOf(2, 3)))
        assertNull(ColumnReorderPlanner.plan(listOf(1, 2), listOf(2, 1, 1)))
        assertNull(ColumnReorderPlanner.plan((1..101).toList(), (1..101).reversed().toList()))
    }
}
