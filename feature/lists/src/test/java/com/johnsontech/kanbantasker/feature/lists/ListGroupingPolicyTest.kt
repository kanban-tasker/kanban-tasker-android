package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskListItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class ListGroupingPolicyTest {
    @Test
    fun `manual grouping honors server sort order`() {
        val groups =
            groupedItems(
                listOf(item(1, sortOrder = 20), item(2, sortOrder = 10)),
                ListGrouping.MANUAL,
                ZoneOffset.UTC,
            )

        assertEquals(listOf(2, 1), groups.single().second.map(TaskListItem::id))
    }

    @Test
    fun `due grouping places undated items last`() {
        val groups =
            groupedItems(
                listOf(
                    item(1),
                    item(2, dueAt = "2026-08-03T12:00:00Z"),
                    item(3, dueAt = "2026-08-02T12:00:00Z"),
                ),
                ListGrouping.DUE_DATE,
                ZoneOffset.UTC,
            )

        assertEquals(listOf("2026-08-02", "2026-08-03", "No due date"), groups.map { it.first })
    }

    @Test
    fun `tag grouping includes multi-tag items once in each tag`() {
        val groups =
            groupedItems(
                listOf(item(1, tags = "Android, Release"), item(2)),
                ListGrouping.TAG,
                ZoneOffset.UTC,
            )

        assertEquals(listOf("Android", "No tag", "Release"), groups.map { it.first })
        assertEquals(listOf(1), groups.first().second.map(TaskListItem::id))
    }

    private fun item(
        id: Int,
        sortOrder: Int = 0,
        dueAt: String? = null,
        tags: String? = null,
    ) = TaskListItem(
        id = id,
        listId = 5,
        title = "Item $id",
        sortOrder = sortOrder,
        dueAt = dueAt?.let(Instant::parse)?.let(::InstantValue),
        tags = tags,
    )
}
