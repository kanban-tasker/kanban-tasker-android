package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.ColumnCatalogWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskEditorReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = TaskEditorReader(api)
    private val board = Board(3, workspaceId = 9, name = "Delivery", notes = "Full notes")
    private val column = KanbanColumn(1, 3, "Open", 0)
    private val tag = TaskTag(7, 9, "Release", colorHex = "#2563EB")

    @Test
    fun `opens actual task details and metadata without reading board tasks or boards catalog`() =
        runTest {
            metadata()
            val task =
                KanbanTask(
                    41,
                    boardId = 3,
                    title = "Full task",
                    category = "Open",
                    description = "Full description".repeat(100),
                )
            coEvery { api.taskMetadata(9, 41) } returns task
            val content = reader.load(9, 3, 41) {}
            assertEquals(task, content.task)
            coVerify(exactly = 0) { api.task(any(), any()) }
            assertEquals(board, content.context.board)
            assertTrue(content.context.columns.isEmpty())
            assertTrue(content.context.tags.isEmpty())
            coVerify(exactly = 0) { api.columns(any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.tags(any(), any(), any()) }
            coVerify(exactly = 0) { api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `new task never issues a task read and moved task uses its real board metadata`() =
        runTest {
            metadata()
            assertNull(reader.load(9, 3, null) {}.task)
            coVerify(exactly = 0) { api.task(any(), any()) }
            val moved = KanbanTask(41, boardId = 3, title = "Moved", category = "Open")
            coEvery { api.taskMetadata(9, 41) } returns moved
            assertEquals(
                3,
                reader
                    .load(9, 2, 41) {}
                    .context.board.id,
            )
            coVerify(exactly = 0) { api.boardMetadata(9, 2) }
        }

    @Test
    fun `editor context never drains the independently owned discovery catalogs`() =
        runTest {
            metadata()
            val second = column.copy(id = 2, columnName = "Done", position = 1)
            coEvery { api.columns(9, 3, null) } returns CollectionPageWire(listOf(wire(column)), "column-next", "column-revision", 2)
            coEvery { api.columns(9, 3, "column-next") } returns
                CollectionPageWire(listOf(wire(second)), collectionVersion = "column-revision")
            coEvery { api.tags(9, null) } returns CollectionPageWire(listOf(tag), "tag-next", "tag-revision", 2)
            coEvery { api.tags(9, "tag-next") } returns
                CollectionPageWire(listOf(tag.copy(id = 8, name = "Android")), collectionVersion = "tag-revision")
            val content = reader.load(9, 3, null) {}
            assertTrue(content.context.columns.isEmpty())
            assertTrue(content.context.tags.isEmpty())
            assertNull(content.task)
            coVerify(exactly = 0) { api.columns(any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.tags(any(), any(), any()) }
        }

    @Test
    fun `ownership checked after task read before issuing any context reads`() =
        runTest {
            var current = true
            coEvery { api.taskMetadata(9, 41) } answers {
                current = false
                KanbanTask(41, boardId = 3, title = "Late", category = "Open")
            }
            assertTrue(runCatching { reader.load(9, 3, 41) { check(current) } }.isFailure)
            coVerify(exactly = 0) { api.boardMetadata(any(), any()) }
            coVerify(exactly = 0) { api.columns(any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.tags(any(), any(), any()) }
        }

    @Test
    fun `rejects wrong task and foreign workspace board metadata`() =
        runTest {
            metadata()
            coEvery { api.taskMetadata(9, 41) } returns KanbanTask(42, boardId = 3, title = "Wrong", category = "Open")
            assertTrue(runCatching { reader.load(9, 3, 41) {} }.isFailure)
            coEvery { api.boardMetadata(9, 3) } returns board.copy(id = 4)
            assertTrue(runCatching { reader.context(9, 3) {} }.isFailure)
            metadata()
            coEvery { api.boardMetadata(9, 3) } returns board.copy(workspaceId = 10)
            assertTrue(runCatching { reader.context(9, 3) {} }.isFailure)
        }

    @Test
    fun `metadata cannot masquerade as an unbounded checklist payload`() =
        runTest {
            coEvery { api.taskMetadata(9, 41) } returns
                KanbanTask(41, 3, "Wrong shape", category = "To Do", steps = listOf(TaskStep(1, 41, "Child", false, 0)))
            assertTrue(runCatching { reader.load(9, 3, 41) {} }.isFailure)
            coVerify(exactly = 0) { api.task(any(), any()) }
            coVerify(exactly = 0) { api.boardMetadata(any(), any()) }
        }

    private fun metadata() {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("boards"))
        coEvery { api.boardMetadata(9, 3) } returns board
        coEvery { api.columns(9, 3, null) } returns CollectionPageWire(listOf(wire(column)), collectionVersion = "r", totalCount = 1)
        coEvery { api.tags(9, null) } returns CollectionPageWire(listOf(tag), collectionVersion = "r", totalCount = 1)
    }

    private fun wire(value: KanbanColumn) = ColumnCatalogWire(value.id, value.boardId, value.columnName, value.position, value)
}
