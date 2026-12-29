package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListCatalogWire
import com.johnsontech.kanbantasker.core.network.ListItemCountsWire
import com.johnsontech.kanbantasker.core.network.ListItemPageWire
import com.johnsontech.kanbantasker.core.network.ListSummaryWire
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.WorkspaceCountsWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.Instant

class ListPagingReadersTest {
    private val api = mockk<KanbanApiService>()
    private val lists = ListCatalogReader(api)
    private val items = ListItemPageReader(api)

    @Test
    fun `default active catalog rejects archived rows and preserves original count contract`() =
        runTest {
            modern()
            coEvery { api.listCatalogPage(1, "", null, 50, null, "active", false) } returns catalog()
            val active = lists.page(1, "", null, null)
            assertEquals(120, active.page.totalCount)
            assertEquals(120, active.activeCount)
            assertEquals(4, active.archivedCount)
            coEvery { api.listCatalogPage(1, "", null, 50, null, "active", false) } returns
                catalog().copy(items = listOf(summary().copy(archivedAt = InstantValue(Instant.EPOCH))))
            assertTrue(runCatching { lists.page(1, "", null, null) }.isFailure)
        }

    @Test
    fun `opt in all catalog preserves archived identity and complete counts without items`() =
        runTest {
            modern()
            val archived = summary().copy(archivedAt = InstantValue(Instant.EPOCH))
            coEvery { api.listCatalogPage(1, "needle", null, 50, null, "all", false) } returns
                catalog().copy(items = listOf(archived), totalCount = 124)
            val all = lists.page(1, " needle ", null, null, includeArchived = true)
            assertEquals(
                archived.archivedAt,
                all.page.items
                    .single()
                    .archivedAt,
            )
            assertEquals(124, all.page.totalCount)
            assertEquals(120, all.activeCount)
            assertEquals(4, all.archivedCount)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
            coVerify(exactly = 0) { api.listMetadata(any(), any()) }
        }

    @Test
    fun `all catalog continuation keeps archive mode and rejects foreign rows`() =
        runTest {
            modern()
            coEvery { api.listCatalogPage(1, "", "next", 50, null, "all", false) } returns
                catalog().copy(totalCount = null, counts = null)
            assertNull(lists.page(1, "", "next", null, includeArchived = true).page.totalCount)
            coEvery { api.listCatalogPage(1, "", "next", 50, null, "all", false) } returns
                catalog().copy(items = listOf(summary().copy(workspaceId = 2)))
            assertTrue(runCatching { lists.page(1, "", "next", null, includeArchived = true) }.isFailure)
        }

    @Test
    fun `catalog summaries preserve full counts ordering and separate editable metadata`() =
        runTest {
            modern()
            coEvery { api.listCatalogPage(1, "", null, 50, null) } returns catalog()
            val result = lists.page(1, " ", null, null)
            assertEquals(120, result.page.totalCount)
            assertEquals(
                "Preview",
                result.page.items
                    .single()
                    .notesPreview,
            )
            assertEquals(
                500,
                result.page.items
                    .single()
                    .itemCount,
            )
            val detail = TaskList(5, 1, "Full name", notes = "Complete notes".repeat(100))
            coEvery { api.listMetadata(1, 5) } returns detail
            assertEquals(detail, lists.metadata(1, 5))
            coVerify(exactly = 0) { api.listCatalogPage(any(), any(), any(), 100, null, "all", true) }
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    @Test
    fun `list anchor and continuation preserve server window without synthesized totals`() =
        runTest {
            modern()
            coEvery { api.listCatalogPage(1, "", null, 50, 5) } returns catalog().copy(isAnchoredWindow = true)
            assertTrue(lists.page(1, "", null, 5).isAnchoredWindow)
            coEvery { api.listCatalogPage(1, "", "next", 50, 5) } returns
                catalog().copy(totalCount = null, counts = null, isAnchoredWindow = true)
            assertNull(lists.page(1, "", "next", 5).page.totalCount)
            coEvery { api.listCatalogPage(1, "", null, 50, 5) } returns catalog()
            assertTrue(runCatching { lists.page(1, "", null, 5) }.isFailure)
        }

    @Test
    fun `foreign list metadata summary and invalid counts are rejected`() =
        runTest {
            modern()
            for (bad in listOf(
                catalog().copy(totalCount = null),
                catalog().copy(counts = null),
                catalog().copy(items = listOf(summary().copy(workspaceId = 2))),
                catalog().copy(items = listOf(summary().copy(completedItemCount = 501))),
            )) {
                coEvery { api.listCatalogPage(1, "", null, 50, null) } returns bad
                assertTrue(runCatching { lists.page(1, "", null, null) }.isFailure)
            }
            coEvery { api.listMetadata(1, 5) } returns TaskList(5, 2, "Foreign")
            assertTrue(runCatching { lists.metadata(1, 5) }.isFailure)
        }

    @Test
    fun `manual item page uses authoritative counts and never enumerates continuation`() =
        runTest {
            modern()
            coEvery { api.listItemPage(1, 5, "", null, true, "Manual", "All", 50, null) } returns itemPage()
            val result = items.page(query(), null)
            assertEquals(120, result.page.totalCount)
            assertEquals(100, result.openCount)
            assertEquals(20, result.completedCount)
            assertEquals(
                "Full notes",
                result.page.items
                    .single()
                    .notes,
            )
            coVerify(exactly = 1) { api.listItemPage(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    @Test
    fun `due ordered title tags search binds allowlisted mode and anchor`() =
        runTest {
            modern()
            coEvery { api.listItemPage(1, 5, "needle", null, false, "Due", "TitleAndTags", 50, 7) } returns
                itemPage().copy(isAnchoredWindow = true)
            val result =
                items.page(
                    query().copy(query = " needle ", includeCompleted = false, order = ListItemPageOrder.DUE, anchorItemId = 7),
                    null,
                )
            assertTrue(result.isAnchoredWindow)
            assertEquals(listOf(7), result.page.items.map { it.id })
        }

    @Test
    fun `item continuation accepts omitted aggregates and preserves returned ordering`() =
        runTest {
            modern()
            coEvery { api.listItemPage(1, 5, "", "cursor", true, "Manual", "All", 50, null) } returns
                itemPage().copy(items = listOf(item(9), item(2)), itemCounts = null, totalCount = null)
            val result = items.page(query(), "cursor")
            assertEquals(listOf(9, 2), result.page.items.map { it.id })
            assertNull(result.page.totalCount)
            assertNull(result.openCount)
        }

    @Test
    fun `invalid foreign duplicate completed and oversized item pages fail closed`() =
        runTest {
            modern()
            val invalid =
                listOf(
                    itemPage().copy(itemCounts = null),
                    itemPage().copy(totalCount = null),
                    itemPage().copy(itemCounts = ListItemCountsWire(100, 19)),
                    itemPage().copy(items = listOf(item().copy(listId = 99))),
                    itemPage().copy(items = listOf(item().copy(workspaceId = 99))),
                    itemPage().copy(items = listOf(item(), item())),
                    itemPage().copy(items = List(51) { item(it + 1) }),
                    itemPage().copy(items = listOf(item().copy(isCompleted = true))),
                )
            for (response in invalid) {
                coEvery { api.listItemPage(1, 5, "", null, false, "Manual", "All", 50, null) } returns response
                assertTrue(runCatching { items.page(query().copy(includeCompleted = false), null) }.isFailure)
            }
        }

    @Test
    fun `exact item detail validates list and account workspace before editing`() =
        runTest {
            coEvery { api.listItemDetail(1, 5, 7) } returns item()
            assertEquals(item(), items.detail(1, 5, 7))
            for (bad in listOf(item(8), item().copy(listId = 6), item().copy(workspaceId = 2))) {
                coEvery { api.listItemDetail(1, 5, 7) } returns bad
                assertTrue(runCatching { items.detail(1, 5, 7) }.isFailure)
            }
        }

    @Test
    fun `missing due ordering capability rejects without complete item enumeration`() =
        runTest {
            modern(listOf("list-items"))
            assertTrue(runCatching { items.page(query().copy(order = ListItemPageOrder.DUE), null) }.isFailure)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
            coVerify(exactly = 0) { api.listItemPage(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `missing title tag search capability rejects rather than filtering a full catalog`() =
        runTest {
            modern(listOf("list-items"))
            assertTrue(runCatching { items.page(query().copy(query = "needle"), null) }.isFailure)
            assertTrue(runCatching { items.page(query().copy(query = "needle"), "oldcursor") }.isFailure)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
            coVerify(exactly = 0) { api.listItemPage(any(), any(), any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `capability or collection authorization dependency errors never fallback`() =
        runTest {
            for (status in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(status)
                assertEquals(status, (runCatching { items.page(query(), null) }.exceptionOrNull() as HttpException).code())
                assertEquals(status, (runCatching { lists.page(1, "", null, null) }.exceptionOrNull() as HttpException).code())
            }
            modern()
            coEvery { api.listItemPage(1, 5, "", null, true, "Manual", "All", 50, null) } throws http(503)
            assertTrue(runCatching { items.page(query(), null) }.exceptionOrNull() is HttpException)
            modern(emptyList())
            assertTrue(runCatching { items.page(query(), null) }.isFailure)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
            coVerify(exactly = 0) { api.listCatalogPage(any(), any(), any(), 100, null, "all", true) }
        }

    @Test
    fun `capability absence rejects list reads without complete catalog enumeration`() =
        runTest {
            coEvery { api.pagingCapabilities() } throws http(404)
            assertTrue(runCatching { lists.page(1, "", null, null) }.isFailure)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    private fun modern(
        collections: List<String> =
            listOf("lists", "list-anchors", "list-items", "list-item-anchors", "list-item-due-order", "list-item-title-tags-search"),
    ) {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, collections)
    }

    private fun query() = ListItemPageQuery(1, 5)

    private fun item(id: Int = 7) = TaskListItem(id, 5, "Item $id", notes = "Full notes")

    private fun itemPage() = ListItemPageWire(listOf(item()), "v1", "next", 120, ListItemCountsWire(100, 20))

    private fun summary() = ListSummaryWire(5, 1, "List", "Preview", "#123456", "list.bullet", 0, 500, 40)

    private fun catalog() = ListCatalogWire(listOf(summary()), "v1", "next", 120, WorkspaceCountsWire(120, 4))

    private fun http(status: Int) = HttpException(Response.error<Any>(status, "{}".toResponseBody()))
}
