package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.network.BoardTaskStepPreviewWire
import com.johnsontech.kanbantasker.core.network.BoardTaskSummaryWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class BoardTaskSummaryReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = BoardTaskSummaryReader(api)
    private val query = BoardTaskPageQuery(2, 3, query = " needle ")

    @Test fun `one owned reader prepares once rather than doubling requests for every page`() =
        runTest {
            modern()
            coEvery { api.boardTaskSummaryPage(1, any()) } returns CollectionPageWire(listOf(wire(7)), null, "revision", 1000)
            repeat(20) { reader.page(1, query) {} }
            coVerify(exactly = 1) { api.pagingCapabilities() }
            coVerify(exactly = 20) { api.boardTaskSummaryPage(1, any()) }
        }

    @Test fun `one read preserves issued cursor totals and bounded display fields without metadata`() =
        runTest {
            modern()
            coEvery { api.boardTaskSummaryPage(1, any()) } answers {
                val parameters = secondArg<Map<String, String>>()
                assertEquals("2", parameters["boardId"])
                assertEquals("3", parameters["effectiveColumnId"])
                assertEquals("needle", parameters["query"])
                assertEquals("50", parameters["pageSize"])
                assertEquals("false", parameters["includeMetadata"])
                CollectionPageWire(listOf(wire(7)), "opaque+/=", "revision", 1000)
            }
            val result = reader.page(1, query) {}
            assertEquals("opaque+/=", result.page.nextCursor)
            assertEquals(1000, result.page.totalCount)
            assertEquals(
                "preview",
                result.page.items
                    .single()
                    .descriptionPreview,
            )
            assertEquals(
                9,
                result.page.items
                    .single()
                    .stepCount,
            )
            assertEquals(
                1,
                result.page.items
                    .single()
                    .stepPreview.size,
            )
            assertEquals(
                "Unknown category",
                result.page.items
                    .single()
                    .category,
            ) // Effective first-column orphan grouping.
            coVerify(exactly = 1) { api.boardTaskSummaryPage(any(), any()) }
            coVerify(exactly = 0) { api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test fun `backward continuations keep the authorized before identity and absent totals`() =
        runTest {
            modern()
            coEvery { api.boardTaskSummaryPage(1, any()) } answers {
                val parameters = secondArg<Map<String, String>>()
                assertEquals("20", parameters["beforeTaskId"])
                assertEquals("opaque+/=", parameters["cursor"])
                CollectionPageWire(listOf(wire(8), wire(9)), null, "revision", isAnchoredWindow = true)
            }
            val page = reader.page(1, query.copy(beforeTaskId = 20, cursor = "opaque+/=")) {}
            assertTrue(page.isAnchoredWindow)
            assertNull(page.page.totalCount)
            assertEquals(listOf(8, 9), page.page.items.map { it.id })
        }

    @Test fun `invalid query never dispatches capabilities or data`() =
        runTest {
            val invalid =
                listOf(
                    query.copy(boardId = 0),
                    query.copy(effectiveColumnId = -1),
                    query.copy(query = "x".repeat(501)),
                    query.copy(sort = "invalid"),
                    query.copy(archive = "invalid"),
                    query.copy(timeZoneId = ""),
                    query.copy(cursor = ""),
                    query.copy(cursor = "x".repeat(4097)),
                    query.copy(anchorTaskId = 0),
                    query.copy(beforeTaskId = -1),
                    query.copy(anchorTaskId = 1, beforeTaskId = 2),
                )
            invalid.forEach { assertTrue(runCatching { reader.page(1, it) {} }.isFailure) }
            assertTrue(runCatching { reader.page(0, query) {} }.isFailure)
            coVerify(exactly = 0) { api.pagingCapabilities() }
            coVerify(exactly = 0) { api.boardTaskSummaryPage(any(), any()) }
        }

    @Test fun `malformed or foreign summary never becomes an editable entity or fake successful page`() =
        runTest {
            modern()
            val row = wire(7)
            val invalid =
                listOf(
                    row.copy(id = 0),
                    row.copy(boardId = 8),
                    row.copy(isArchived = true),
                    row.copy(descriptionPreview = "x".repeat(257)),
                    row.copy(stepCount = -1),
                    row.copy(completedStepCount = 10),
                    row.copy(attachmentCount = -1),
                    row.copy(stepPreview = List(4) { BoardTaskStepPreviewWire(it + 1, "s", false, it) }),
                    row.copy(stepPreview = listOf(row.stepPreview.single(), row.stepPreview.single())),
                    row.copy(stepPreview = listOf(BoardTaskStepPreviewWire(0, "s", false, 1))),
                )
            invalid.forEach {
                coEvery { api.boardTaskSummaryPage(1, any()) } returns CollectionPageWire(listOf(it), null, "revision", 1)
                assertTrue(runCatching { reader.page(1, query) {} }.isFailure)
            }
        }

    @Test fun `invalid envelope and nonprogressing cursor reject without traversing more pages`() =
        runTest {
            modern()
            val valid = CollectionPageWire(listOf(wire(7)), null, "revision", 1)
            listOf(
                valid.copy(collectionVersion = ""),
                valid.copy(collectionVersion = "legacy"),
                valid.copy(totalCount = null),
                valid.copy(totalCount = 0),
                valid.copy(nextCursor = ""),
                valid.copy(isAnchoredWindow = true),
                valid.copy(items = listOf(wire(7), wire(7)), totalCount = 2),
                valid.copy(items = List(51) { wire(it + 1) }, totalCount = 51),
            ).forEach {
                coEvery { api.boardTaskSummaryPage(1, any()) } returns it
                assertTrue(runCatching { reader.page(1, query) {} }.isFailure)
            }
            coEvery { api.boardTaskSummaryPage(1, any()) } returns valid.copy(nextCursor = "next")
            assertTrue(runCatching { reader.page(1, query.copy(cursor = "next")) {} }.isFailure)
        }

    @Test fun `anchor landing must match and before window must exclude its boundary`() =
        runTest {
            modern()
            coEvery { api.boardTaskSummaryPage(1, any()) } returns
                CollectionPageWire(listOf(wire(7)), null, "revision", 1, isAnchoredWindow = true)
            assertTrue(runCatching { reader.page(1, query.copy(anchorTaskId = 8)) {} }.isFailure)
            assertTrue(runCatching { reader.page(1, query.copy(beforeTaskId = 7)) {} }.isFailure)
            assertEquals(
                7,
                reader
                    .page(1, query.copy(anchorTaskId = 7)) {}
                    .page.items
                    .single()
                    .id,
            )
        }

    @Test fun `contract absence and transport denial never enumerate complete tasks`() =
        runTest {
            for (status in listOf(404, 405, 401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(status)
                assertTrue(runCatching { reader.page(1, query) {} }.isFailure)
            }
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("tasks"))
            assertTrue(runCatching { reader.page(1, query) {} }.isFailure)
            coVerify(exactly = 0) { api.boardTaskSummaryPage(any(), any()) }
            coVerify(exactly = 0) { api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test fun `authority is checked after both capability and final HTTP response`() =
        runTest {
            modern()
            val stale = IllegalStateException("owner changed")
            assertSame(stale, runCatching { reader.page(1, query) { throw stale } }.exceptionOrNull())
            coVerify(exactly = 0) { api.boardTaskSummaryPage(any(), any()) }
            coEvery { api.boardTaskSummaryPage(1, any()) } returns CollectionPageWire(listOf(wire(7)), null, "revision", 1)
            var checks = 0
            assertSame(stale, runCatching { reader.page(1, query) { if (++checks == 2) throw stale } }.exceptionOrNull())
        }

    private fun modern() {
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(1, 50, 100, listOf("tasks", "task-effective-columns", "task-before-anchors"))
    }

    private fun wire(id: Int) =
        BoardTaskSummaryWire(
            id,
            2,
            "Task",
            "preview",
            "Unknown category",
            10,
            "None",
            "",
            false,
            false,
            null,
            null,
            null,
            null,
            9,
            2,
            1,
            "None",
            listOf(BoardTaskStepPreviewWire(1, "step", false, 0)),
        )

    private fun http(status: Int) = HttpException(Response.error<Unit>(status, "{}".toResponseBody()))
}
