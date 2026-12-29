package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardChoiceReverseProofTest {
    @Test fun `deleted reverse proof boundary preserves old interval after one independent scope proof`() =
        runTest {
            val repository = ProofRepository()
            val paging = BoardChoicePaging(repository, backgroundScope)
            runCurrent()
            paging.open(7)
            runCurrent()
            val old = paging.state.value
            paging.observe(BoardChoiceViewport(40, 17, old.readerGeneration, old.publication))
            repository.removed = true
            paging.retry()
            runCurrent()
            assertEquals(old.items, paging.state.value.items)
            assertEquals(
                40,
                paging.state.value.viewport
                    ?.id,
            )
            assertEquals(
                17,
                paging.state.value.viewport
                    ?.offset,
            )
            assertNull(paging.state.value.totalCount)
            assertNull(paging.state.value.collectionVersion)
            assertTrue(paging.state.value.refreshRequired)
            assertTrue(paging.state.value.error is AppError.Conflict)
            assertEquals(listOf("first", "anchor:40", "before:40", "first"), repository.reads)
        }

    private class ProofRepository : BoardCatalogRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 1, 1, 1))
        val reads = mutableListOf<String>()
        var removed = false

        override suspend fun page(
            workspaceId: Int,
            query: String,
            cursor: String?,
            includeArchived: Boolean,
            anchorBoardId: Int?,
            expectedOwner: CollectionOwner?,
            beforeBoardId: Int?,
        ): Outcome<BoardCatalogPage> {
            assertEquals(collectionOwner.value, expectedOwner)
            reads +=
                when {
                    anchorBoardId != null -> "anchor:$anchorBoardId"
                    beforeBoardId != null -> "before:$beforeBoardId"
                    else -> "first"
                }
            if (beforeBoardId != null) return Outcome.Failure(AppError.NotFound())
            val ids =
                if (anchorBoardId !=
                    null
                ) {
                    (anchorBoardId until anchorBoardId + 50).toList()
                } else {
                    (1..51).filterNot { removed && it == 40 }.take(50)
                }
            val rows = ids.map { BoardCatalogItem(it, workspaceId, "Board $it", "") }
            return Outcome.Success(
                BoardCatalogPage(
                    CollectionPage(rows, "next", if (removed) "v2" else "v1", 1000),
                    1000,
                    0,
                    anchorBoardId != null,
                ),
            )
        }

        override suspend fun metadata(
            workspaceId: Int,
            boardId: Int,
            expectedOwner: CollectionOwner?,
        ) = Outcome.Success(Board(boardId, workspaceId, name = "Board"))
    }
}
