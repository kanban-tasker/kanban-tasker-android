package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.InstantValue
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class KoraBoardChoicesTest {
    @Test
    fun `All boards refresh is bounded and missing unlocked selection resolves to All boards`() =
        runTest {
            val repository = repository()
            val choices = KoraBoardChoices(repository, backgroundScope) { _, _ -> }
            assertEquals(Outcome.Success(emptyList<Board>()), choices.refreshSelected(1, null, false))
            coVerify(exactly = 0) { repository.page(any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { repository.metadata(any(), any()) }
            coEvery { repository.metadata(1, 5) } returns Outcome.Failure(AppError.NotFound("Removed"))
            assertEquals(Outcome.Success(emptyList<Board>()), choices.refreshSelected(1, 5, false))
            assertTrue(choices.refreshSelected(1, 5, true) is Outcome.Failure)
        }

    @Test
    fun `archived unlocked choice clears but locked conversation keeps exact identity`() =
        runTest {
            val repository = repository()
            val choices = KoraBoardChoices(repository, backgroundScope) { _, _ -> }
            val board = Board(5, 1, name = "Archived", archivedAt = InstantValue(Instant.parse("2026-09-29T00:00:00Z")))
            coEvery { repository.metadata(1, 5) } returns Outcome.Success(board)
            assertEquals(Outcome.Success(emptyList<Board>()), choices.refreshSelected(1, 5, false))
            assertEquals(Outcome.Success(listOf(board)), choices.refreshSelected(1, 5, true))
            coEvery { repository.metadata(1, 5) } returns Outcome.Success(board.copy(workspaceId = 99))
            assertTrue(choices.refreshSelected(1, 5, true) is Outcome.Failure)
        }

    private fun repository(): BoardCatalogRepository =
        mockk<BoardCatalogRepository>().also {
            every { it.collectionOwner } returns MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
        }
}
