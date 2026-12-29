package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.ListCardPageQuery
import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListCardCountsWire
import com.johnsontech.kanbantasker.core.network.ListCatalogWire
import com.johnsontech.kanbantasker.core.network.ListSummaryWire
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

class ListCardPageReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = ListCardPageReader(api)

    @Test fun `item search keeps zero match configured cards with authoritative workspace total`() =
        runTest {
            modern()
            coEvery { api.listCardsPage(1, "needle", null, false, "Due", "TitleAndTags", 50, null) } returns page()
            val result = reader.page(ListCardPageQuery(1, " needle ", false, ListItemPageOrder.DUE), null)
            assertEquals(listOf(5), result.page.items.map { it.id })
            assertEquals(
                0,
                result.page.items
                    .single()
                    .itemCount,
            )
            assertEquals(125, result.matchedItemCount)
            assertEquals(120, result.page.totalCount)
            coVerify(exactly = 0) { api.listCatalogPage(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    @Test fun `continuation retains anchored acknowledgment without inventing totals`() =
        runTest {
            modern()
            coEvery { api.listCardsPage(1, "", "opaque", true, "Manual", "TitleAndTags", 50, 5) } returns
                page().copy(totalCount = null, listCardCounts = null, isAnchoredWindow = true)
            val result = reader.page(ListCardPageQuery(1, anchorListId = 5), "opaque")
            assertTrue(result.isAnchoredWindow)
            assertNull(result.page.totalCount)
            assertNull(result.matchedItemCount)
        }

    @Test fun `foreign duplicate or missing whole counts cannot masquerade as empty search`() =
        runTest {
            modern()
            for (invalid in listOf(
                page().copy(totalCount = null),
                page().copy(listCardCounts = null),
                page().copy(listCardCounts = ListCardCountsWire(-1)),
                page().copy(items = listOf(summary().copy(workspaceId = 9))),
                page().copy(items = listOf(summary(), summary())),
            )) {
                coEvery { api.listCardsPage(1, "", null, true, "Manual", "TitleAndTags", 50, null) } returns invalid
                assertTrue(runCatching { reader.page(ListCardPageQuery(1), null) }.isFailure)
            }
        }

    @Test fun `missing list card capability rejects instead of enumerating catalogs`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("lists"))
            assertTrue(runCatching { reader.page(ListCardPageQuery(1, "needle"), null) }.isFailure)
            coVerify(exactly = 0) { api.listItems(any(), any()) }
            assertTrue(runCatching { reader.page(ListCardPageQuery(1), "moderncursor") }.isFailure)
        }

    @Test fun `authorization and dependency errors never invoke full legacy enumeration`() =
        runTest {
            for (status in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws HttpException(Response.error<Any>(status, "{}".toResponseBody()))
                assertEquals(status, (runCatching { reader.page(ListCardPageQuery(1), null) }.exceptionOrNull() as HttpException).code())
            }
            modern()
            coEvery { api.listCardsPage(1, "", null, true, "Manual", "TitleAndTags", 50, null) } throws
                HttpException(Response.error<Any>(503, "{}".toResponseBody()))
            assertTrue(runCatching { reader.page(ListCardPageQuery(1), null) }.exceptionOrNull() is HttpException)
            coVerify(exactly = 0) { api.listCatalogPage(any(), any(), any(), 100, null, "all", true) }
        }

    private fun modern() {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("list-cards"))
    }

    private fun summary() = ListSummaryWire(5, 1, "Configured empty", "Preview", "#123456", "list.bullet", 0, 0, 0)

    private fun page() = ListCatalogWire(listOf(summary()), "v1", "next", 120, listCardCounts = ListCardCountsWire(125))
}
