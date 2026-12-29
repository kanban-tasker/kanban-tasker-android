package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.network.BoardCatalogWire
import com.johnsontech.kanbantasker.core.network.BoardSummaryWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.WorkspaceCountsWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.time.Instant

class BoardCatalogReaderTest {
    private val api = mockk<KanbanApiService>()
    private val reader = BoardCatalogReader(api)

    @Test
    fun `reverse board seek is exclusive scoped and preserves cursor binding without metadata enumeration`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("boards", "board-before-anchors"))
            coEvery { api.boardCatalogPage(6, "raw query", null, "active", beforeBoardId = 75) } returns
                page(listOf(summary(72), summary(74))).copy(isAnchoredWindow = true)
            coEvery { api.boardCatalogPage(6, "raw query", "next", "active", beforeBoardId = 75) } returns
                page(listOf(summary(70))).copy(totalCount = null, counts = null, isAnchoredWindow = true)
            assertEquals(
                listOf(72, 74),
                reader
                    .seekPage(6, "raw query", null, false, BoardCatalogSeek(beforeBoardId = 75))
                    .page.items
                    .map { it.id },
            )
            assertTrue(reader.seekPage(6, "raw query", "next", false, BoardCatalogSeek(beforeBoardId = 75)).isAnchoredWindow)
            coVerify(exactly = 0) { api.boardMetadata(any(), any()) }
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any(), any(), true, any()) }
        }

    @Test
    fun `missing reverse capability mixed seek boundary and foreign seek rows fail closed`() =
        runTest {
            modern()
            assertTrue(runCatching { reader.seekPage(6, "", null, true, BoardCatalogSeek(beforeBoardId = 75)) }.isFailure)
            assertTrue(runCatching { reader.seekPage(6, "", null, true, BoardCatalogSeek(72, 75)) }.isFailure)
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("boards", "board-before-anchors", "board-anchors"))
            for (rows in listOf(listOf(summary(75)), listOf(summary(72).copy(workspaceId = 9)), listOf(summary(72), summary(72)))) {
                coEvery { api.boardCatalogPage(6, "", null, "all", beforeBoardId = 75) } returns page(rows).copy(isAnchoredWindow = true)
                assertTrue(runCatching { reader.seekPage(6, "", null, true, BoardCatalogSeek(beforeBoardId = 75)) }.isFailure)
            }
            coEvery { api.boardCatalogPage(6, "", null, "all", anchorBoardId = 75) } returns
                page(listOf(summary(72))).copy(isAnchoredWindow = true)
            assertTrue(runCatching { reader.page(6, "", null, anchorBoardId = 75) }.isFailure)
        }

    @Test
    fun `anchored board discovery retains scope and whole totals across continuation`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("boards", "board-anchors"))
            coEvery { api.boardCatalogPage(6, "", null, "all", 50, 75) } returns
                page(listOf(summary(75))).copy(nextCursor = "next", isAnchoredWindow = true)
            coEvery { api.boardCatalogPage(6, "", "next", "all", 50, 75) } returns
                page(listOf(summary(76))).copy(totalCount = null, counts = null, isAnchoredWindow = true)
            val first = reader.page(6, "", null, anchorBoardId = 75)
            assertTrue(first.isAnchoredWindow)
            assertEquals(500, first.page.totalCount)
            assertTrue(reader.page(6, "", "next", anchorBoardId = 75).isAnchoredWindow)
            modern()
            assertTrue(runCatching { reader.page(6, "", null, anchorBoardId = 75) }.isFailure)
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any(), any(), true) }
            coVerify(exactly = 2) { api.boardCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `board anchor acknowledgment cannot silently reset to beginning`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("boards", "board-anchors"))
            coEvery { api.boardCatalogPage(6, "", null, "all", 50, 75) } returns page(listOf(summary(1)))
            assertTrue(runCatching { reader.page(6, "", null, anchorBoardId = 75) }.isFailure)
        }

    @Test
    fun `discovery preserves summary identity counts and server order without editable substitution`() =
        runTest {
            modern()
            coEvery { api.boardCatalogPage(6, "needle", null, "all", 50) } returns
                page(listOf(summary(8, "Zulu"), summary(2, "Alpha")))
            val result = reader.page(6, " needle ", null)
            assertEquals(listOf(8, 2), result.page.items.map { it.id })
            assertEquals(500, result.page.totalCount)
            assertEquals(600, result.activeCount)
            assertEquals(5, result.archivedCount)
            assertTrue(result.page.items.all { it.legacyDetails == null })
            assertEquals(
                "Preview",
                result.page.items
                    .first()
                    .notesPreview,
            )
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any(), any(), true) }
            coVerify(exactly = 0) { api.boardMetadata(any(), any()) }
        }

    @Test
    fun `default archive scope preserves legacy library and active scope is explicit`() =
        runTest {
            modern()
            val archived = summary(9).copy(archivedAt = InstantValue(Instant.parse("2026-09-01T00:00:00Z")))
            coEvery { api.boardCatalogPage(6, "", null, "all", 50) } returns page(listOf(summary(), archived))
            assertEquals(
                listOf(8, 9),
                reader
                    .page(6, "", null)
                    .page.items
                    .map { it.id },
            )
            coEvery { api.boardCatalogPage(6, "", null, "active", 50) } returns page(listOf(summary()))
            assertEquals(
                listOf(8),
                reader
                    .page(6, "", null, includeArchived = false)
                    .page.items
                    .map { it.id },
            )
        }

    @Test
    fun `metadata returns full notes through exact authorized read`() =
        runTest {
            modern()
            val full = Board(8, workspaceId = 6, name = "Board", notes = "Full notes ".repeat(100))
            coEvery { api.boardMetadata(6, 8) } returns full
            assertEquals(full, reader.metadata(6, 8))
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any(), any(), true) }
        }

    @Test
    fun `metadata foreign identity and missing modern totals are rejected`() =
        runTest {
            modern()
            for (invalid in listOf(Board(9, 6, name = "Other"), Board(8, 7, name = "Other"))) {
                coEvery { api.boardMetadata(6, 8) } returns invalid
                assertTrue(runCatching { reader.metadata(6, 8) }.isFailure)
            }
            for (invalid in listOf(page().copy(counts = null), page().copy(totalCount = null), page().copy(totalCount = 0))) {
                coEvery { api.boardCatalogPage(6, "", null, "all", 50) } returns invalid
                assertTrue(runCatching { reader.page(6, "", null) }.isFailure)
            }
        }

    @Test
    fun `continuation does not synthesize totals and never traverses next page`() =
        runTest {
            modern()
            coEvery { api.boardCatalogPage(6, "", "cursor", "all", 50) } returns
                BoardCatalogWire(listOf(summary()), "next", "revision")
            val result = reader.page(6, "", "cursor")
            assertNull(result.page.totalCount)
            assertNull(result.activeCount)
            coVerify(exactly = 1) { api.boardCatalogPage(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `whole capability absence cannot use a retired full board transport`() =
        runTest {
            coEvery { api.pagingCapabilities() } throws http(404)
            assertTrue(runCatching { reader.page(6, "complete", null) }.isFailure)
            assertTrue(runCatching { reader.metadata(6, 8) }.isFailure)
            assertTrue(runCatching { reader.page(6, "", "cursor") }.isFailure)
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any()) }
        }

    @Test
    fun `authorization dependency and missing modern capability never downgrade`() =
        runTest {
            for (status in listOf(401, 403, 429, 503)) {
                coEvery { api.pagingCapabilities() } throws http(status)
                assertEquals(status, (runCatching { reader.page(6, "", null) }.exceptionOrNull() as HttpException).code())
            }
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, emptyList())
            assertTrue(runCatching { reader.metadata(6, 8) }.isFailure)
            coVerify(exactly = 0) { api.boardCatalogPage(any(), any(), any(), any(), any(), any(), true) }
        }

    @Test
    fun `foreign scope oversized page and excessive search are rejected`() =
        runTest {
            modern()
            for (invalid in listOf(page(listOf(summary().copy(workspaceId = 9))), page(List(51) { summary(it + 1) }))) {
                coEvery { api.boardCatalogPage(6, "", null, "all", 50) } returns invalid
                assertTrue(runCatching { reader.page(6, "", null) }.isFailure)
            }
            assertTrue(runCatching { reader.page(6, "x".repeat(501), null) }.isFailure)
        }

    private fun modern() {
        coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("boards"))
    }

    private fun summary(
        id: Int = 8,
        name: String = "Board",
    ) = BoardSummaryWire(id, 6, name, "Preview", taskCount = 50)

    private fun page(items: List<BoardSummaryWire> = listOf(summary())) =
        BoardCatalogWire(items, "next", "revision", 500, WorkspaceCountsWire(600, 5))

    private fun http(status: Int) = HttpException(Response.error<Any>(status, "{}".toResponseBody()))
}
