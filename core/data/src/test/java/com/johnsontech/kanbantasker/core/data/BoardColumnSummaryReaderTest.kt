package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.network.BoardColumnCountsWire
import com.johnsontech.kanbantasker.core.network.BoardColumnSummaryPageWire
import com.johnsontech.kanbantasker.core.network.BoardColumnSummaryWire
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

class BoardColumnSummaryReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = BoardColumnSummaryReader(api)
    private val query = BoardColumnPageQuery(query = " needle ")

    @Test fun `canonical column counts and exact orphan default are read without task enumeration`() =
        runTest {
            modern()
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } answers {
                val parameters = thirdArg<Map<String, String>>()
                assertEquals("needle", parameters["query"])
                assertEquals("50", parameters["pageSize"])
                assertEquals("manual", parameters["sort"])
                assertEquals("active", parameters["archive"])
                assertEquals("UTC", parameters["timeZoneId"])
                page()
            }
            val result = reader.page(1, 2, query) {}
            assertEquals(5000L, result.matchedTaskCount)
            assertEquals(
                2000L,
                result.page.items
                    .single()
                    .taskCount,
            )
            assertEquals(
                "Backlog ",
                result.page.items
                    .single()
                    .defaultCategory,
            )
            assertEquals(
                "Review",
                result.page.items
                    .single()
                    .column.columnName,
            )
            assertEquals(
                300.0,
                result.page.items
                    .single()
                    .column.width,
            )
            coVerify(exactly = 0) { api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test fun `owned preparation is coalesced and only issued continuation is retained`() =
        runTest {
            modern()
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns page().copy(nextCursor = "issued+/=")
            val first = reader.page(1, 2, query) {}
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } answers {
                assertEquals("issued+/=", thirdArg<Map<String, String>>()["cursor"])
                page().copy(totalCount = null, boardColumnCounts = null)
            }
            repeat(10) { assertNull(reader.page(1, 2, query.copy(cursor = first.page.nextCursor)) {}.matchedTaskCount) }
            coVerify(exactly = 1) { api.pagingCapabilities() }
            coVerify(exactly = 11) { api.boardColumnSummaryPage(any(), any(), any()) }
        }

    @Test fun `anchor identity must be the first configured column`() =
        runTest {
            modern()
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns page().copy(isAnchoredWindow = true)
            assertTrue(reader.page(1, 2, query.copy(anchorColumnId = 3)) {}.isAnchoredWindow)
            coVerify(exactly = 1) { api.boardColumnSummaryPage(1, 2, match { it["anchorColumnId"] == "3" }) }
            reject { reader.page(1, 2, query.copy(anchorColumnId = 4)) {} }
        }

    @Test fun `invalid queries cannot dispatch capabilities or header reads`() =
        runTest {
            val invalid =
                listOf(
                    query.copy(query = "x".repeat(501)),
                    query.copy(cursor = ""),
                    query.copy(cursor = "x".repeat(4097)),
                    query.copy(archive = "unknown"),
                    query.copy(sort = "unknown"),
                    query.copy(timeZoneId = ""),
                    query.copy(anchorColumnId = 0),
                    query.copy(beforeColumnId = 0),
                    query.copy(anchorColumnId = 3, beforeColumnId = 4),
                )
            for (request in invalid) reject { reader.page(1, 2, request) {} }
            reject { reader.page(0, 2, query) {} }
            reject { reader.page(1, 0, query) {} }
            coVerify(exactly = 0) { api.pagingCapabilities() }
            coVerify(exactly = 0) { api.boardColumnSummaryPage(any(), any(), any()) }
        }

    @Test fun `reverse header seek carries only real before identity and rejects inclusive rows`() =
        runTest {
            modern()
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } answers {
                val parameters = thirdArg<Map<String, String>>()
                assertEquals("4", parameters["beforeColumnId"])
                assertNull(parameters["anchorColumnId"])
                page().copy(isAnchoredWindow = true)
            }
            assertTrue(reader.page(1, 2, query.copy(beforeColumnId = 4)) {}.isAnchoredWindow)
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns
                page().copy(items = listOf(column().copy(id = 4)), isAnchoredWindow = true)
            reject { reader.page(1, 2, query.copy(beforeColumnId = 4)) {} }
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns page()
            reject { reader.page(1, 2, query.copy(beforeColumnId = 4)) {} }
        }

    @Test fun `missing reverse capability cannot dispatch a silently ignored seek`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(
                    1,
                    50,
                    100,
                    listOf("effective-board-columns", "task-effective-columns", "task-effective-column-move"),
                )
            reject { reader.page(1, 2, query.copy(beforeColumnId = 4)) {} }
            coVerify(exactly = 0) { api.boardColumnSummaryPage(any(), any(), any()) }
        }

    @Test fun `missing effective contract does not fall back to a complete snapshot`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("configured-columns"))
            reject { reader.page(1, 2, query) {} }
            coVerify(exactly = 0) { api.boardColumnSummaryPage(any(), any(), any()) }
            coVerify(exactly = 0) { api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test fun `malformed counts identities and envelope cannot populate the header`() =
        runTest {
            modern()
            val valid = page()
            val malformed =
                listOf(
                    valid.copy(collectionVersion = "legacy"),
                    valid.copy(nextCursor = ""),
                    valid.copy(totalCount = null),
                    valid.copy(boardColumnCounts = null),
                    valid.copy(boardColumnCounts = BoardColumnCountsWire(-1)),
                    valid.copy(boardColumnCounts = BoardColumnCountsWire(1)),
                    valid.copy(isAnchoredWindow = true),
                    valid.copy(items = List(51) { column().copy(id = it + 1) }),
                    valid.copy(items = listOf(column(), column())),
                )
            for (response in malformed) {
                coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns response
                reject { reader.page(1, 2, query) {} }
            }
            val malformedRows =
                listOf(
                    column().copy(id = 0),
                    column().copy(boardId = 9),
                    column().copy(groupKey = "orphan"),
                    column().copy(defaultCategory = null),
                    column().copy(taskCount = -1),
                    column().copy(maxTaskLimit = -1),
                    column().copy(width = Double.NaN),
                    column().copy(width = 0.0),
                )
            for (row in malformedRows) {
                coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns valid.copy(items = listOf(row))
                reject { reader.page(1, 2, query) {} }
            }
        }

    @Test fun `authority checked after preparation and after response before exposing headers`() =
        runTest {
            modern()
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns page()
            var checks = 0
            reject {
                reader.page(1, 2, query) {
                    checks++
                    check(checks < 2)
                }
            }
            assertEquals(2, checks)
            coVerify(exactly = 1) { api.boardColumnSummaryPage(any(), any(), any()) }
        }

    @Test fun `disjoint effective counts cannot exceed the matched total or overflow arithmetic`() =
        runTest {
            modern()
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns
                page().copy(
                    items = listOf(column().copy(taskCount = 3000), column().copy(id = 4, taskCount = 3000)),
                )
            reject { reader.page(1, 2, query) {} }
            coEvery { api.boardColumnSummaryPage(1, 2, any()) } returns
                page().copy(
                    items = listOf(column().copy(taskCount = Long.MAX_VALUE), column().copy(id = 4, taskCount = 1)),
                    boardColumnCounts = BoardColumnCountsWire(Long.MAX_VALUE),
                )
            reject { reader.page(1, 2, query) {} }
        }

    private fun modern() {
        coEvery { api.pagingCapabilities() } returns
            PagingCapabilitiesWire(
                1,
                50,
                100,
                listOf(
                    "effective-board-columns",
                    "effective-column-before-anchors",
                    "task-effective-columns",
                    "task-effective-column-move",
                ),
            )
    }

    private fun page() = BoardColumnSummaryPageWire(listOf(column()), null, "revision", 5, boardColumnCounts = BoardColumnCountsWire(5000))

    private fun column() = BoardColumnSummaryWire(3, 2, "Review", "", 1, 0, 300.0, "#112233", false, false, false, 2000, "Backlog ")

    private suspend fun reject(operation: suspend () -> Unit) {
        val error = runCatching { operation() }.exceptionOrNull()
        assertTrue("Expected contract rejection", error is IllegalArgumentException || error is IllegalStateException)
    }
}
