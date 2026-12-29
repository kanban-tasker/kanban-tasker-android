package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import com.johnsontech.kanbantasker.core.model.ListTagGroupSeek
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListItemPageWire
import com.johnsontech.kanbantasker.core.network.ListTagGroupCountsWire
import com.johnsontech.kanbantasker.core.network.ListTagGroupPageWire
import com.johnsontech.kanbantasker.core.network.ListTagGroupWire
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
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

class ListTagPageReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = ListTagPageReader(api)
    private val query = ListItemPageQuery(1, 5, query = "needle", includeCompleted = false)

    @Test fun `group identity stays opaque and untagged is separate from a literal same named tag`() =
        runTest {
            modern()
            coEvery { api.listTagGroupsPage(1, 5, "needle", null, false) } returns groups()
            val result = reader.groups(query.copy(query = " needle "), null)
            assertEquals(listOf(true, false), result.page.items.map { it.isUntagged })
            assertEquals(listOf("Untagged", "Untagged"), result.page.items.map { it.displayValue })
            assertEquals(
                listOf(ListTagGroupKey.Protected("opaque-none"), ListTagGroupKey.Protected("opaque-real")),
                result.page.items.map { it.key },
            )
            assertEquals(100, result.uniqueItemCount)
            assertEquals(130, result.membershipCount)
            assertEquals(10, result.page.totalCount)
        }

    @Test fun `group item page needs complete total but not normal list item counts`() =
        runTest {
            modern()
            val item = TaskListItem(50, 5, "Item", notes = "Full notes", tags = "alpha", workspaceId = 1)
            coEvery { api.listTagGroupItemsPage(1, 5, "opaque+/=", "needle", null, false) } returns
                ListItemPageWire(listOf(item), "v1", "next", 99)
            val page = reader.items(query, ListTagGroupKey.Protected("opaque+/="), null)
            assertEquals(99, page.totalCount)
            assertEquals("Full notes", page.items.single().notes)
            coEvery { api.listTagGroupItemsPage(1, 5, "opaque+/=", "needle", "next", false) } returns
                ListItemPageWire(listOf(item.copy(id = 51)), "v1")
            assertNull(reader.items(query, ListTagGroupKey.Protected("opaque+/="), "next").totalCount)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    @Test fun `invalid aggregate counts duplicate handles and foreign item scope fail closed`() =
        runTest {
            modern()
            for (bad in listOf(
                groups().copy(listTagGroupCounts = null),
                groups().copy(items = listOf(groups().items.first(), groups().items.first())),
                groups().copy(listTagGroupCounts = ListTagGroupCountsWire(150, 130, 10)),
                groups().copy(listTagGroupCounts = ListTagGroupCountsWire(100, 130, 11)),
            )) {
                coEvery { api.listTagGroupsPage(1, 5, "needle", null, false) } returns bad
                assertTrue(runCatching { reader.groups(query, null) }.isFailure)
            }
            coEvery { api.listTagGroupItemsPage(1, 5, "opaque", "needle", null, false) } returns
                ListItemPageWire(listOf(TaskListItem(50, 5, "Foreign", workspaceId = 9)), "v1", totalCount = 1)
            assertTrue(runCatching { reader.items(query, ListTagGroupKey.Protected("opaque"), null) }.isFailure)
        }

    @Test fun `missing tag capability never constructs groups or items from a complete catalog`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("list-items"))
            val complete = query.copy(query = "")
            assertTrue(runCatching { reader.groups(complete, null) }.isFailure)
            assertTrue(runCatching { reader.items(complete, ListTagGroupKey.Protected("old"), null) }.isFailure)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
            coVerify(exactly = 0) { api.listTagGroupsPage(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.listTagGroupItemsPage(any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test fun `expired handle and unavailable projection never cause full legacy enumeration`() =
        runTest {
            modern()
            for (status in listOf(400, 401, 403, 409, 429, 503)) {
                coEvery { api.listTagGroupItemsPage(1, 5, "opaque", "needle", null, false) } throws
                    HttpException(Response.error<Any>(status, "{}".toResponseBody()))
                val error = runCatching { reader.items(query, ListTagGroupKey.Protected("opaque"), null) }.exceptionOrNull()
                assertEquals(status, (error as HttpException).code())
            }
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    @Test fun `whole absent contract rejects groups and retained handles before any item read`() =
        runTest {
            coEvery { api.pagingCapabilities() } throws HttpException(Response.error<Unit>(404, "{}".toResponseBody()))
            assertTrue(runCatching { reader.groups(query, null) }.isFailure)
            assertTrue(runCatching { reader.items(query, ListTagGroupKey.Protected("retained"), "cursor") }.isFailure)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    private fun modern() {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("list-item-tag-groups"))
    }

    @Test fun `reversible groups require stable keys and transmit the protected handle rather than identity`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("list-item-tag-groups", "list-tag-reversible-windows"))
            val seek = ListTagGroupSeek(before = ListTagGroupKey.Protected("protected+/=", "a".repeat(64)))
            val wire = groups().copy(items = groups().items.mapIndexed { index, group -> group.copy(groupKey = "$index".repeat(64)) })
            coEvery { api.listTagGroupsPage(1, 5, "needle", null, false, beforeGroupHandle = "protected+/=") } returns wire

            assertEquals(
                "0".repeat(64),
                (
                    reader
                        .groups(query, null, seek)
                        .page.items
                        .first()
                        .key as ListTagGroupKey.Protected
                ).identity,
            )
            coEvery { api.listTagGroupsPage(1, 5, "needle", null, false, beforeGroupHandle = "protected+/=") } returns groups()
            assertTrue(runCatching { reader.groups(query, null, seek) }.isFailure)
        }

    @Test fun `earlier and anchored group item reads transmit item seeks without enumerating the list`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("list-item-tag-groups", "list-tag-reversible-windows"))
            coEvery { api.listTagGroupItemsPage(1, 5, "opaque", "needle", null, false, beforeItemId = 9) } returns
                ListItemPageWire(listOf(TaskListItem(8, 5, "Earlier", workspaceId = 1)), "v1", totalCount = 20)
            coEvery { api.listTagGroupItemsPage(1, 5, "opaque", "needle", null, false, anchorItemId = 8) } returns
                ListItemPageWire(listOf(TaskListItem(8, 5, "Anchored", workspaceId = 1)), "v1", totalCount = 20)

            assertEquals(
                8,
                reader
                    .items(query.copy(beforeItemId = 9), ListTagGroupKey.Protected("opaque"), null)
                    .items
                    .single()
                    .id,
            )
            assertEquals(
                8,
                reader
                    .items(query.copy(anchorItemId = 8), ListTagGroupKey.Protected("opaque"), null)
                    .items
                    .single()
                    .id,
            )
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    private fun groups() =
        ListTagGroupPageWire(
            listOf(ListTagGroupWire("opaque-none", true, "Untagged", 5), ListTagGroupWire("opaque-real", false, "Untagged", 8)),
            "v1",
            "next",
            10,
            ListTagGroupCountsWire(100, 130, 10),
        )
}
