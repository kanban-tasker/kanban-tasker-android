package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListCatalogWire
import com.johnsontech.kanbantasker.core.network.ListSummaryWire
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListMetadataCollectionReaderTest {
    private val api = mockk<KanbanApiService>()
    private val list = TaskList(1, 7, "Full list", notes = "Long notes".repeat(100), colorHex = "#abcdef", sortOrder = 8)

    private fun item(value: TaskList) =
        ListSummaryWire(
            value.id,
            value.workspaceId,
            value.name,
            "Preview",
            value.colorHex,
            value.iconKey,
            value.sortOrder,
            0,
            0,
            metadata = value,
        )

    @Test fun `canonical continuations preserve full editable metadata`() =
        runTest {
            val second = list.copy(id = 2)
            coEvery { api.listCatalogPage(7, "", null, 100, null, "all", true) } returns
                ListCatalogWire(listOf(item(list)), "v1", "next", 2)
            coEvery { api.listCatalogPage(7, "", "next", 100, null, "all", true) } returns
                ListCatalogWire(listOf(item(second)), "v1", totalCount = 2)
            assertEquals(listOf(list, second), api.readListMetadataCatalog(7) {})
        }

    @Test fun `missing or foreign editable metadata is rejected`() =
        runTest {
            for (invalid in listOf(
                item(list).copy(metadata = null),
                item(list).copy(metadata = list.copy(notes = null)),
                item(list).copy(metadata = list.copy(workspaceId = 8)),
                item(list).copy(metadata = list.copy(sortOrder = 9)),
            )) {
                coEvery { api.listCatalogPage(7, "", null, 100, null, "all", true) } returns
                    ListCatalogWire(listOf(invalid), "v1", totalCount = 1)
                assertTrue(runCatching { api.readListMetadataCatalog(7) {} }.exceptionOrNull() is IllegalArgumentException)
            }
        }
}
