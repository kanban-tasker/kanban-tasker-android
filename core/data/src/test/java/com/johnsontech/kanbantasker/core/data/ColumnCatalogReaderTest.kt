package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.ColumnCatalogWire
import com.johnsontech.kanbantasker.core.network.ColumnSelectionWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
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

class ColumnCatalogReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = ColumnCatalogReader(api)

    @Test fun `one configured page preserves full details order counts and continuation`() =
        runTest {
            modern()
            coEvery { api.configuredColumnsPage(1, 2, "needle", null, 50) } returns
                CollectionPageWire(listOf(wire(8), wire(3)), "next", "revision", 500)
            val page = reader.page(1, 2, " needle ", null)
            assertEquals(listOf(8, 3), page.items.map { it.id })
            assertEquals(500, page.totalCount)
            assertEquals("next", page.nextCursor)
            assertEquals("#123456", page.items.first().colorHex)
            coVerify(exactly = 1) { api.configuredColumnsPage(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.columns(any(), any()) }
        }

    @Test fun `continuation preserves absent totals and exact detail reauthorizes identity`() =
        runTest {
            modern()
            coEvery { api.configuredColumnsPage(1, 2, "", "next", 50) } returns
                CollectionPageWire(listOf(wire(8)), null, "revision")
            assertNull(reader.page(1, 2, "", "next").totalCount)
            coEvery { api.configuredColumnDetail(1, 2, 8) } returns ColumnSelectionWire(wire(8))
            assertEquals(8, reader.detail(1, 2, 8).id)
            coEvery { api.configuredColumnDetail(1, 2, 8) } returns ColumnSelectionWire(wire(9))
            assertTrue(runCatching { reader.detail(1, 2, 8) }.isFailure)
        }

    @Test fun `foreign board partial detail mismatched metadata and duplicate identity fail closed`() =
        runTest {
            modern()
            val valid = wire(8)
            val invalid =
                listOf(
                    valid.copy(details = null),
                    valid.copy(boardId = 3),
                    valid.copy(details = valid.details!!.copy(boardId = 3)),
                    valid.copy(details = valid.details!!.copy(id = 9)),
                    valid.copy(name = "Different"),
                    valid.copy(position = 8),
                )
            for (item in invalid) {
                coEvery { api.configuredColumnsPage(1, 2, "", null, 50) } returns
                    CollectionPageWire(listOf(item), null, "revision", 1)
                assertTrue(runCatching { reader.page(1, 2, "", null) }.isFailure)
            }
            coEvery { api.configuredColumnsPage(1, 2, "", null, 50) } returns
                CollectionPageWire(listOf(valid, valid), null, "revision", 2)
            assertTrue(runCatching { reader.page(1, 2, "", null) }.isFailure)
        }

    @Test fun `invalid page counts sizes versions and queries do not silently degrade`() =
        runTest {
            modern()
            val valid = CollectionPageWire(listOf(wire(8)), null, "revision", 1)
            for (page in listOf(
                valid.copy(totalCount = null),
                valid.copy(totalCount = 0),
                valid.copy(collectionVersion = ""),
                valid.copy(nextCursor = ""),
                valid.copy(items = List(51) { wire(it + 1) }),
            )) {
                coEvery { api.configuredColumnsPage(1, 2, "", null, 50) } returns page
                assertTrue(runCatching { reader.page(1, 2, "", null) }.isFailure)
            }
            assertTrue(runCatching { reader.page(1, 2, "x".repeat(501), null) }.isFailure)
            coVerify(exactly = 0) { api.columns(any(), any()) }
        }

    @Test fun `whole capability absence never enumerates or manufactures a column page`() =
        runTest {
            coEvery { api.pagingCapabilities() } throws http(404)
            assertTrue(runCatching { reader.page(1, 2, "", null) }.isFailure)
            assertTrue(runCatching { reader.detail(1, 2, 8) }.isFailure)
            assertTrue(runCatching { reader.named(1, 2, "Column 8") }.isFailure)
            assertTrue(runCatching { reader.page(1, 2, "", "next") }.isFailure)
            for (code in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(code)
                assertTrue(runCatching { reader.page(1, 2, "", null) }.isFailure)
            }
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("configured-columns"))
            assertTrue(runCatching { reader.page(1, 2, "", null) }.isFailure)
            coVerify(exactly = 0) { api.columns(any(), any()) }
        }

    private fun modern() {
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(1, 50, 100, listOf("configured-columns", "configured-column-details"))
    }

    @Test fun `named saved destination uses exact selection without collection traversal`() =
        runTest {
            modern()
            coEvery { api.configuredColumnNamed(1, 2, "Column 8") } returns ColumnSelectionWire(wire(8))
            assertEquals(8, reader.named(1, 2, "Column 8")?.id)
            coEvery { api.configuredColumnNamed(1, 2, "Missing") } returns ColumnSelectionWire(null)
            assertNull(reader.named(1, 2, "Missing"))
            coVerify(exactly = 0) { api.columns(any(), any()) }
            coVerify(exactly = 0) { api.configuredColumnsPage(any(), any(), any(), any(), any()) }
        }

    private fun wire(id: Int) =
        ColumnCatalogWire(
            id,
            2,
            "Column $id",
            1,
            KanbanColumn(id, 2, "Column $id", 1, colorHex = "#123456"),
        )

    private fun http(code: Int) = HttpException(Response.error<Unit>(code, "{}".toResponseBody()))
}
