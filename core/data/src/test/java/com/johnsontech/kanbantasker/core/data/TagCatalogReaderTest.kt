package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TagCatalogReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = TagCatalogReader(api)
    private val capabilities = PagingCapabilitiesWire(1, 50, 100, listOf("tags", "tag-catalog-anchors"))
    private val page =
        CollectionPageWire(
            listOf(TaskTag(7, 1, "Custom", colorHex = "#336699")),
            null,
            "100",
            1,
            isAnchoredWindow = true,
        )

    @Test fun `server search and inclusive anchor preserve exact selected color without full catalog`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns capabilities
            coEvery { api.tagCatalogPage(1, "Custom", null, 7, null, 50) } returns page
            val result = reader.page(1, TagCatalogQuery(" Custom ", anchorTagId = 7, collectionVersion = "99"))
            assertEquals(
                "#336699",
                result.page.items
                    .single()
                    .colorHex,
            )
            assertEquals("100", result.page.collectionVersion)
            assertTrue(result.isAnchoredWindow)
            coVerify(exactly = 0) { api.tags(any(), any(), any()) }
        }

    @Test fun `nearest previous seek uses server order and excludes the current head`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns capabilities
            coEvery { api.tagCatalogPage(1, "", null, null, 8, 50) } returns page
            assertEquals(
                listOf(7),
                reader
                    .page(1, TagCatalogQuery(beforeTagId = 8, collectionVersion = "100"))
                    .page.items
                    .map { it.id },
            )
        }

    @Test fun `missing seek capability fails explicitly without reading legacy tags`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns capabilities.copy(collections = listOf("tags"))
            assertTrue(runCatching { reader.page(1, TagCatalogQuery()) }.isFailure)
            coVerify(exactly = 0) { api.tagCatalogPage(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.tags(any(), any(), any()) }
        }

    @Test fun `invalid seek combinations and oversized queries never reach network`() =
        runTest {
            val invalid =
                listOf(
                    TagCatalogQuery(anchorTagId = 0),
                    TagCatalogQuery(beforeTagId = -1),
                    TagCatalogQuery(anchorTagId = 7, beforeTagId = 8),
                    TagCatalogQuery(cursor = "cursor", anchorTagId = 7),
                    TagCatalogQuery("x".repeat(501)),
                )
            invalid.forEach { assertTrue(runCatching { reader.page(1, it) }.isFailure) }
            coVerify(exactly = 0) { api.pagingCapabilities() }
        }

    @Test fun `foreign duplicate oversized and missing count responses fail closed`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns capabilities
            val invalid =
                listOf(
                    page.copy(collectionVersion = ""),
                    page.copy(totalCount = null),
                    page.copy(items = listOf(page.items.single().copy(workspaceId = 2))),
                    page.copy(items = page.items + page.items),
                    page.copy(items = List(51) { page.items.single().copy(id = it + 1) }),
                    page.copy(nextCursor = ""),
                )
            invalid.forEach { response ->
                coEvery { api.tagCatalogPage(1, "", null, null, null, 50) } returns response
                assertTrue(runCatching { reader.page(1, TagCatalogQuery()) }.isFailure)
            }
        }
}
