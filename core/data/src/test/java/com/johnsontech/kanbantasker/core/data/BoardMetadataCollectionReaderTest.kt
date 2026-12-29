package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardMetadataCollectionReaderTest {
    private val api = mockk<KanbanApiService>()

    @Test
    fun `full metadata preserves editable notes through canonical continuations`() =
        runTest {
            val first = Board(1, workspaceId = 7, name = "First", notes = "Full notes".repeat(100))
            val second = Board(2, workspaceId = 7, name = "Second", notes = "")
            coEvery { api.boardCatalogPage(7, "", null, "all", 100, null, true) } returns
                listOf(first).asBoardMetadataPage().copy(nextCursor = "next", totalCount = 2)
            coEvery { api.boardCatalogPage(7, "", "next", "all", 100, null, true) } returns
                listOf(second).asBoardMetadataPage().copy(totalCount = 2)
            assertEquals(listOf(first, second), api.readBoardMetadataCatalog(7) {})
            coVerify(exactly = 2) { api.boardCatalogPage(7, "", any(), "all", 100, null, true) }
        }

    @Test
    fun `missing or mismatched metadata cannot become editable board data`() =
        runTest {
            val board = Board(1, workspaceId = 7, name = "Board", notes = "Full notes")
            val page = listOf(board).asBoardMetadataPage()
            val item = page.items.single()
            for (invalid in listOf(
                item.copy(metadata = null),
                item.copy(metadata = board.copy(notes = null)),
                item.copy(metadata = board.copy(workspaceId = 8)),
                item.copy(metadata = board.copy(name = "Different")),
            )) {
                coEvery { api.boardCatalogPage(7, "", null, "all", 100, null, true) } returns
                    page.copy(items = listOf(invalid))
                assertTrue(runCatching { api.readBoardMetadataCatalog(7) {} }.exceptionOrNull() is IllegalArgumentException)
            }
        }
}
