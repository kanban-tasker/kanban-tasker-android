package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.ColumnCatalogWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColumnCollectionReaderTest {
    private val api = mockk<KanbanApiService>()

    @Test
    fun `configured column catalog retains full details through continuations`() =
        runTest {
            val first = KanbanColumn(1, 9, "First", 0, maxTaskLimit = 21, isCompleted = true)
            val second = KanbanColumn(2, 9, "Second", 1)
            coEvery { api.columns(7, 9, null, 100) } returns
                CollectionPageWire(listOf(ColumnCatalogWire(1, 9, "First", 0, first)), "next", "v1")
            coEvery { api.columns(7, 9, "next", 100) } returns listOf(second).asColumnPage()
            assertEquals(listOf(first, second), api.readConfiguredColumnCatalog(7, 9))
        }

    @Test
    fun `missing full details cannot replace editable columns`() =
        runTest {
            coEvery { api.columns(7, 9, null, 100) } returns
                CollectionPageWire(listOf(ColumnCatalogWire(1, 9, "First", 0)), null, "v1")
            assertTrue(runCatching { api.readConfiguredColumnCatalog(7, 9) }.exceptionOrNull() is IllegalArgumentException)
        }
}
