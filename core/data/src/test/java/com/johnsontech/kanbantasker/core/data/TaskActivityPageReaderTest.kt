package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskActivityPageQuery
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
import java.time.Instant

class TaskActivityPageReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = TaskActivityPageReader(api)
    private val query = TaskActivityPageQuery(9, 41)
    private val row = TaskActivityEntry(8, 41, authorDisplayName = "Fixture", body = "A comment", createdAt = InstantValue(Instant.EPOCH))

    @Test
    fun `one bounded activity page carries whole count without full task`() =
        runTest {
            capabilities()
            coEvery { api.taskActivity(9, 41, null, 50, null, null) } returns page()
            val result = reader.page(query) {}
            assertEquals(1000, result.page.totalCount)
            assertEquals(listOf(row), result.page.items)
            coVerify(exactly = 1) { api.taskActivity(9, 41, null, 50, null, null) }
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test
    fun `inclusive anchor continuation stays on its revision`() =
        runTest {
            capabilities()
            coEvery { api.taskActivity(9, 41, null, 50, 8, null) } returns page(anchored = true)
            coEvery { api.taskActivity(9, 41, "next", 50, 8, null) } returns
                CollectionPageWire(listOf(row.copy(id = 7)), collectionVersion = "1", isAnchoredWindow = true)
            reader.page(query.copy(anchorActivityId = 8)) {}
            val result = reader.page(query.copy(cursor = "next", anchorActivityId = 8, collectionVersion = "1")) {}
            assertEquals(listOf(7), result.page.items.map(TaskActivityEntry::id))
            assertEquals(null, result.page.totalCount)
        }

    @Test
    fun `backward seek preserves newest first display and whole count`() =
        runTest {
            capabilities()
            val rows = listOf(row.copy(id = 10), row.copy(id = 9))
            coEvery { api.taskActivity(9, 41, null, 50, null, 8) } returns page(rows, true)
            val result = reader.page(query.copy(beforeActivityId = 8, collectionVersion = "1")) {}
            assertEquals(rows, result.page.items)
            assertEquals(1000, result.page.totalCount)
        }

    @Test
    fun `retired owner cannot dispatch after held capability read`() =
        runTest {
            var current = true
            coEvery { api.pagingCapabilities() } answers {
                current = false
                supported()
            }
            assertTrue(runCatching { reader.page(query) { check(current) } }.isFailure)
            coVerify(exactly = 0) { api.taskActivity(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `unsupported server never falls back to full task`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("task-activity"))
            assertTrue(runCatching { reader.page(query) {} }.isFailure)
            coVerify(exactly = 0) { api.taskActivity(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.task(any(), any()) }
        }

    @Test
    fun `invalid scope and competing seeks fail before network`() =
        runTest {
            listOf(
                query.copy(workspaceId = 0),
                query.copy(taskId = 0),
                query.copy(anchorActivityId = 0),
                query.copy(beforeActivityId = -1),
                query.copy(anchorActivityId = 8, beforeActivityId = 9),
                query.copy(cursor = "next", beforeActivityId = 8),
            ).forEach { assertTrue(runCatching { reader.page(it) {} }.isFailure) }
            coVerify(exactly = 0) { api.pagingCapabilities() }
        }

    @Test
    fun `malformed identity order deleted rows and counts are rejected`() =
        runTest {
            capabilities()
            listOf(
                page().copy(collectionVersion = ""),
                page().copy(items = listOf(row.copy(id = 0))),
                page().copy(items = listOf(row.copy(taskId = 42))),
                page().copy(items = listOf(row, row)),
                page().copy(items = listOf(row, row.copy(id = 9))),
                page().copy(items = listOf(row.copy(deletedAt = row.createdAt))),
                page().copy(items = (1..51).reversed().map { row.copy(id = it) }),
                page().copy(totalCount = 0),
                page().copy(totalCount = null),
            ).forEach {
                coEvery { api.taskActivity(9, 41, null, 50, null, null) } returns it
                assertTrue(runCatching { reader.page(query) {} }.isFailure)
            }
        }

    @Test
    fun `ignored seeks and nonprogressing cursor are rejected`() =
        runTest {
            capabilities()
            coEvery { api.taskActivity(9, 41, null, 50, 8, null) } returns page(listOf(row.copy(id = 7)), true)
            assertTrue(runCatching { reader.page(query.copy(anchorActivityId = 8)) {} }.isFailure)
            coEvery { api.taskActivity(9, 41, null, 50, null, 8) } returns page(anchored = true)
            assertTrue(runCatching { reader.page(query.copy(beforeActivityId = 8)) {} }.isFailure)
            coEvery { api.taskActivity(9, 41, "next", 50, null, null) } returns page()
            assertTrue(runCatching { reader.page(query.copy(cursor = "next")) {} }.isFailure)
        }

    @Test
    fun `valid changed revision is explicit conflict`() =
        runTest {
            capabilities()
            coEvery { api.taskActivity(9, 41, null, 50, null, null) } returns page().copy(collectionVersion = "2")
            assertTrue(
                runCatching { reader.page(query.copy(collectionVersion = "1")) {} }.exceptionOrNull() is ActivityCollectionChangedException,
            )
        }

    private fun page(
        rows: List<TaskActivityEntry> = listOf(row),
        anchored: Boolean = false,
    ) = CollectionPageWire(rows, nextCursor = "next", collectionVersion = "1", totalCount = 1000, isAnchoredWindow = anchored)

    private fun capabilities() {
        coEvery { api.pagingCapabilities() } returns supported()
    }

    private fun supported() =
        PagingCapabilitiesWire(
            1,
            50,
            100,
            listOf("task-activity", "task-activity-anchors", "task-activity-before-anchors"),
        )
}
