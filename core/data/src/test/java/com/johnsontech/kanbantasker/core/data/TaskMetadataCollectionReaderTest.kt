package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskMetadataCollectionReaderTest {
    private val api = mockk<KanbanApiService>()

    @Test
    fun `full scalar metadata and authoritative counts survive canonical continuations`() =
        runTest {
            val first = task(1).copy(description = "Full description".repeat(100), checklistCount = 12, completedChecklistCount = 9)
            val second = task(2)
            coEvery { api.taskCatalogPage(7, 3, true, null, 100, true) } returns
                listOf(first).asTaskMetadataPage().copy(nextCursor = "next")
            coEvery { api.taskCatalogPage(7, 3, true, "next", 100, true) } returns listOf(second).asTaskMetadataPage()
            val result = api.readTaskMetadataCatalog(7, 3) {}
            assertEquals(listOf(1, 2), result.map { it.id })
            assertEquals(first.description, result.first().description)
            assertEquals(12, result.first().effectiveChecklistCount)
            assertEquals(9, result.first().effectiveCompletedChecklistCount)
            assertTrue(result.first().steps.isEmpty())
            coVerify(exactly = 2) { api.taskCatalogPage(7, 3, true, any(), 100, true) }
        }

    @Test
    fun `incomplete or foreign metadata and invalid counts are rejected`() =
        runTest {
            val task = task(1)
            val page = listOf(task).asTaskMetadataPage()
            val item = page.items.single()
            for (invalid in listOf(
                item.copy(metadata = null),
                item.copy(metadata = task.copy(description = null)),
                item.copy(metadata = task.copy(boardId = 4)),
                item.copy(metadata = task.copy(category = "Closed")),
                item.copy(completedStepCount = 1),
            )) {
                coEvery { api.taskCatalogPage(7, 3, true, null, 100, true) } returns page.copy(items = listOf(invalid))
                assertTrue(runCatching { api.readTaskMetadataCatalog(7, 3) {} }.exceptionOrNull() is IllegalArgumentException)
            }
        }

    private fun task(id: Int) = KanbanTask(id, 3, "Task", description = "", category = "Review")
}
