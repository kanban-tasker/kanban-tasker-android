package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListCatalogItem
import com.johnsontech.kanbantasker.core.model.ListTagGroup
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.TaskListItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ListScrollEdgesTest {
    private val session = ListPageSession(CollectionOwner("fixture", 1, 1, 1), 1, 1)
    private val card = ListCatalogItem(1, 1, "Delivery", "", "#336699", "list", 0, 500, 0)
    private val items = ListItemPagingState(items = (1..50).map { TaskListItem(it, 1, "Item $it") }, publication = 17)
    private val page =
        ListsPagingState(
            session,
            ListCardPagingState(items = listOf(card), publication = 12),
            mapOf(1 to ListVisibleWindowState(items = items)),
        )

    @Test
    fun `edge thresholds exclude absent and middle rows`() {
        assertFalse(nearListEdge(-1, 50, true))
        assertFalse(nearListEdge(-1, 50, false))
        assertFalse(nearListEdge(25, 50, true))
        assertFalse(nearListEdge(25, 50, false))
        assertTrue(nearListEdge(3, 50, true))
        assertTrue(nearListEdge(46, 50, false))
    }

    @Test
    fun `item edges carry the exact session and publication in each direction`() {
        val rows = pagedListRows(page)
        val earlier = listScrollEdges(page, rows, rows.filterIsInstance<ListPagedRow.Item>().take(2), true)
        val later = listScrollEdges(page, rows, rows.filterIsInstance<ListPagedRow.Item>().takeLast(2), false)
        val target = ListPageTarget(session, 1)

        assertTrue(ListPagedAction.WindowEdge(target, 17, true) in earlier)
        assertTrue(ListPagedAction.WindowEdge(target, 17, false) in later)
        assertTrue(ListPagedAction.CatalogEdge(session, 12, false) in later)
        assertTrue(listScrollEdges(page, rows, listOf(rows[25]), false).isEmpty())
    }

    @Test
    fun `empty and retired session views cannot request pages`() {
        val rows = pagedListRows(page)

        assertTrue(listScrollEdges(page, rows, emptyList(), false).isEmpty())
        assertTrue(listScrollEdges(page.copy(session = null), rows, rows.take(2), true).isEmpty())
    }

    @Test
    fun `tag header and expanded item edges belong to different publications`() {
        val first = group("first")
        val last = group("last")
        val tagged =
            page.copy(
                windows =
                    mapOf(
                        1 to
                            ListVisibleWindowState(
                                tags = ListTagPagingState(groups = listOf(first, last), publication = 19),
                                groupItems = mapOf(last.key to items),
                            ),
                    ),
            )
        val rows = pagedListRows(tagged)
        val visible = rows.filterIsInstance<ListPagedRow.Item>().takeLast(2)
        val edges = listScrollEdges(tagged, rows, visible, false)

        assertTrue(ListPagedAction.WindowEdge(ListPageTarget(session, 1), 19, false) in edges)
        assertTrue(ListPagedAction.WindowEdge(ListPageTarget(session, 1), 17, false, last.key) in edges)
    }

    @Test
    fun `first visible tagged row wins the header checkpoint even if another header is visible`() {
        val first = group("first")
        val last = group("last")
        val visible = listOf(ListPagedRow.Item(1, items.items.first(), 1, first.key), ListPagedRow.Group(1, last, 2, false))
        val memories = listViewportMemories(session, visible)

        assertEquals(ListPagedAction.RememberGroup(ListPageTarget(session, 1), first.key), memories.last())
    }

    @Test
    fun `restoration uses the owned expanded item before its group and catalog header`() {
        val selected = group("selected")
        val tagged =
            page.copy(
                catalog = page.catalog.copy(restoreListId = 1, restoreGeneration = 2),
                windows =
                    mapOf(
                        1 to
                            ListVisibleWindowState(
                                tags = ListTagPagingState(groups = listOf(selected), restoredGroup = selected.key, restoreGeneration = 3),
                                groupItems = mapOf(selected.key to items.copy(restoredItemId = 20, restoreGeneration = 4)),
                            ),
                    ),
            )
        val rows = pagedListRows(tagged)
        val restoration = requireNotNull(listViewportRestoration(tagged, rows))

        assertEquals(ListPagedRow.Item(1, items.items[19], 1, selected.key).key, restoration.key)
        assertEquals(4L, restoration.generation)
        val collapsed = tagged.copy(windows = mapOf(1 to requireNotNull(tagged.windows[1]).copy(groupItems = emptyMap())))
        assertEquals(ListPagedRow.Group(1, selected, 1, false).key, listViewportRestoration(collapsed, pagedListRows(collapsed))?.key)
    }

    private fun group(identity: String) = ListTagGroup(ListTagGroupKey.Protected("handle-$identity", identity), false, identity, 50)
}
