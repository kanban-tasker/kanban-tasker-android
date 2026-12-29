package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListResultWindowTest {
    @Test fun `overlapping rows retain display order but use the newest protected handle`() {
        val old = ListTagGroup(ListTagGroupKey.Protected("old", "stable"), false, "Tag", 1)
        val renewed = old.copy(key = ListTagGroupKey.Protected("new", "stable"))
        for (direction in listOf(ListLoadDirection.EARLIER, ListLoadDirection.LATER)) {
            val retained = requireNotNull(retainListWindow(listOf(old), listOf(renewed), direction, old.key, ListTagGroup::key))

            assertEquals(1, retained.rows.size)
            assertEquals("new", (retained.rows.single().key as ListTagGroupKey.Protected).handle)
        }
    }

    @Test fun `later trim preserves visible identity and drops only earlier rows`() {
        val result = requireNotNull(retainListWindow((1..200).toList(), (200..249).toList(), ListLoadDirection.LATER, 150) { it })

        assertEquals((50..249).toList(), result.rows)
        assertTrue(result.droppedEarlier)
        assertFalse(result.droppedLater)
    }

    @Test fun `earlier trim preserves visible identity and drops only later rows`() {
        val result = requireNotNull(retainListWindow((51..250).toList(), (1..50).toList(), ListLoadDirection.EARLIER, 100) { it })

        assertEquals((1..200).toList(), result.rows)
        assertTrue(result.droppedLater)
    }

    @Test fun `a batch cannot evict the current visible anchor`() {
        assertNull(retainListWindow((1..200).toList(), (201..250).toList(), ListLoadDirection.LATER, 20) { it })
        assertNull(retainListWindow((51..250).toList(), (1..50).toList(), ListLoadDirection.EARLIER, 230) { it })
    }

    @Test fun `a fresh cursor without new rows is not progress`() {
        assertFalse(listPageAdvanced(listOf(1, 2), listOf(2), "renewed", ListLoadDirection.LATER) { it })
        assertTrue(listPageAdvanced(listOf(1, 2), listOf(2, 3), "renewed", ListLoadDirection.LATER) { it })
    }
}
