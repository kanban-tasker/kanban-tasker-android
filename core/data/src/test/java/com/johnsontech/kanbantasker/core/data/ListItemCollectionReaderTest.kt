package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListItemCollectionReaderTest {
    private val api = mockk<KanbanApiService>()

    @Test
    fun `complete items retain full fields and consume every continuation`() =
        runTest {
            val first = TaskListItem(1, 5, "First", notes = "Complete notes", workspaceId = 1)
            val second = TaskListItem(2, 5, "Second", isCompleted = true, workspaceId = 1)
            coEvery { api.listItems(1, 5, null, 100, true) } returns CollectionPageWire(listOf(first), "next", "v1")
            coEvery { api.listItems(1, 5, "next", 100, true) } returns CollectionPageWire(listOf(second), null, "v1")
            assertEquals(listOf(first, second), api.readListItemCatalog(1, 5))
            coVerify(exactly = 1) { api.listItems(1, 5, "next", 100, true) }
        }

    @Test
    fun `owner change cannot dispatch another item page or return partial items`() =
        runTest {
            var current = true
            coEvery { api.listItems(1, 5, null, 100, true) } coAnswers {
                current = false
                CollectionPageWire(listOf(TaskListItem(1, 5, "First")), "next", "v1")
            }
            val failure =
                runCatching {
                    api.readListItemCatalog(1, 5) { if (!current) throw CancellationException("Owner changed") }
                }.exceptionOrNull()
            assertTrue(failure is CancellationException)
            coVerify(exactly = 0) { api.listItems(1, 5, "next", 100, true) }
        }
}
