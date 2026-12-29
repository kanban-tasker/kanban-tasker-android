package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.TaskChecklistPageQuery
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.TaskStepCountsWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskChecklistPageReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = TaskChecklistPageReader(api)
    private val query = TaskChecklistPageQuery(9, 41)
    private val row = TaskStep(8, 41, "A checklist item", false, 10)

    @Test
    fun `inline preview requests a smaller page and rejects oversized responses`() =
        runTest {
            capabilities()
            coEvery { api.steps(9, 41, null, 20, null, null) } returns page()
            assertEquals(listOf(row), reader.page(query.copy(pageSize = 20)) {}.page.items)
            coEvery { api.steps(9, 41, null, 20, null, null) } returns
                page().copy(
                    items = List(21) { row.copy(id = it + 1, position = it) },
                )
            assertTrue(runCatching { reader.page(query.copy(pageSize = 20)) {} }.isFailure)
        }

    @Test
    fun `invalid preview limits fail before any network request`() =
        runTest {
            listOf(0, 51).forEach { size ->
                assertTrue(runCatching { reader.page(query.copy(pageSize = size)) {} }.isFailure)
            }
            coVerify(exactly = 0) { api.steps(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `one bounded page carries whole checklist counts without full task read`() =
        runTest {
            capabilities()
            coEvery { api.steps(9, 41, null, 50, null, null) } returns page()
            val result = reader.page(query) {}
            assertEquals(1000, result.page.totalCount)
            assertEquals(750, result.completedCount)
            assertEquals(listOf(row), result.page.items)
            coVerify(exactly = 1) { api.steps(9, 41, null, 50, null, null) }
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test
    fun `inclusive anchor and cursor remain bound to one revision`() =
        runTest {
            capabilities()
            coEvery { api.steps(9, 41, null, 50, 8, null) } returns page(anchored = true)
            coEvery { api.steps(9, 41, "next", 50, 8, null) } returns
                CollectionPageWire(listOf(row.copy(id = 9, position = 11)), collectionVersion = "1", isAnchoredWindow = true)
            reader.page(query.copy(anchorStepId = 8)) {}
            val result = reader.page(query.copy(cursor = "next", anchorStepId = 8, collectionVersion = "1")) {}
            assertEquals(listOf(9), result.page.items.map(TaskStep::id))
            assertEquals(null, result.completedCount)
            coVerify(exactly = 1) { api.steps(9, 41, "next", 50, 8, null) }
        }

    @Test
    fun `backward seek returns display order and authoritative whole counts`() =
        runTest {
            capabilities()
            val rows = listOf(row.copy(id = 5, position = 8), row.copy(id = 6, position = 9))
            coEvery { api.steps(9, 41, null, 50, null, 8) } returns page(rows, anchored = true)
            val result = reader.page(query.copy(beforeStepId = 8, collectionVersion = "1")) {}
            assertEquals(listOf(5, 6), result.page.items.map(TaskStep::id))
            assertEquals(1000, result.page.totalCount)
            assertEquals(750, result.completedCount)
        }

    @Test
    fun `owner retirement while capabilities wait prevents task request`() =
        runTest {
            var current = true
            coEvery { api.pagingCapabilities() } answers {
                current = false
                supported()
            }
            assertTrue(runCatching { reader.page(query) { check(current) } }.isFailure)
            coVerify(exactly = 0) { api.steps(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `required contract never falls back to legacy full task`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("task-steps"))
            assertTrue(runCatching { reader.page(query) {} }.isFailure)
            coVerify(exactly = 0) { api.steps(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test
    fun `invalid scope and contradictory seeks fail before network`() =
        runTest {
            val queries =
                listOf(
                    query.copy(workspaceId = 0),
                    query.copy(taskId = 0),
                    query.copy(anchorStepId = 0),
                    query.copy(beforeStepId = -1),
                    query.copy(anchorStepId = 8, beforeStepId = 9),
                    query.copy(cursor = "next", beforeStepId = 8),
                )
            queries.forEach { assertTrue(runCatching { reader.page(it) {} }.isFailure) }
            coVerify(exactly = 0) { api.pagingCapabilities() }
        }

    @Test
    fun `malformed rows order and counts are rejected`() =
        runTest {
            capabilities()
            val malformed =
                listOf(
                    page().copy(collectionVersion = ""),
                    page().copy(items = listOf(row.copy(taskId = 42))),
                    page().copy(items = listOf(row.copy(id = 0))),
                    page().copy(items = listOf(row, row)),
                    page().copy(items = listOf(row, row.copy(id = 9, position = 9))),
                    page().copy(items = (1..51).map { row.copy(id = it, position = it) }),
                    page().copy(totalCount = 0),
                    page().copy(totalCount = null),
                    page().copy(stepCounts = null),
                    page().copy(stepCounts = TaskStepCountsWire(-1)),
                    page().copy(stepCounts = TaskStepCountsWire(1001)),
                    page().copy(stepCounts = TaskStepCountsWire(1000)),
                )
            malformed.forEach {
                coEvery { api.steps(9, 41, null, 50, null, null) } returns it
                assertTrue(runCatching { reader.page(query) {} }.isFailure)
            }
        }

    @Test
    fun `ignored anchors and repeated cursors never authorize continuation`() =
        runTest {
            capabilities()
            coEvery { api.steps(9, 41, null, 50, 8, null) } returns page(listOf(row.copy(id = 9)), anchored = true)
            assertTrue(runCatching { reader.page(query.copy(anchorStepId = 8)) {} }.isFailure)
            coEvery { api.steps(9, 41, null, 50, null, 8) } returns page(anchored = true)
            assertTrue(runCatching { reader.page(query.copy(beforeStepId = 8)) {} }.isFailure)
            coEvery { api.steps(9, 41, "next", 50, null, null) } returns page()
            assertTrue(runCatching { reader.page(query.copy(cursor = "next")) {} }.isFailure)
        }

    @Test
    fun `shape valid changed revision is an explicit conflict`() =
        runTest {
            capabilities()
            coEvery { api.steps(9, 41, null, 50, null, null) } returns page().copy(collectionVersion = "2")
            val failure = runCatching { reader.page(query.copy(collectionVersion = "1")) {} }.exceptionOrNull()
            assertTrue(failure is ChecklistCollectionChangedException)
        }

    @Test
    fun `negative positions and tied positions retain deterministic identity order`() =
        runTest {
            capabilities()
            val rows = listOf(row.copy(id = 5, position = -42), row.copy(id = 6, position = -42))
            coEvery { api.steps(9, 41, null, 50, null, null) } returns page(rows)
            assertEquals(rows, reader.page(query) {}.page.items)
        }

    private fun page(
        rows: List<TaskStep> = listOf(row),
        anchored: Boolean = false,
    ) = CollectionPageWire(
        rows,
        nextCursor = "next",
        collectionVersion = "1",
        totalCount = 1000,
        isAnchoredWindow = anchored,
        stepCounts = TaskStepCountsWire(750),
    )

    private fun capabilities() {
        coEvery { api.pagingCapabilities() } returns supported()
    }

    private fun supported() =
        PagingCapabilitiesWire(
            1,
            50,
            100,
            listOf("task-steps", "task-step-anchors", "task-step-before-anchors", "task-step-counts"),
        )
}
