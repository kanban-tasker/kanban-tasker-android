package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardColumnSummaryPage
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardReadSessionTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val selection = BoardTaskWindowSelection(owner, 1, 2)

    @Test fun `route startup reads one metadata record and task-free headers without enumerating tasks`() =
        runTest {
            val source = Source()
            val reads = BoardReadSession(source, source, source, backgroundScope)
            reads.open(selection)
            runCurrent()
            assertEquals(1, source.metadataReads)
            assertEquals(1, source.headerQueries.size)
            assertTrue(source.taskQueries.isEmpty())
            assertEquals(50, reads.state.value.headers.items.size)
            assertTrue(requireNotNull(reads.state.value.board).tasks.isEmpty())
            assertEquals(owner, reads.state.value.owner)
            assertTrue(reads.setVisible(setOf(3, 4), reads.state.value.generation))
            runCurrent()
            assertEquals(listOf(3, 4), source.taskQueries.map { it.effectiveColumnId })
            assertEquals(
                100,
                reads.state.value.tasks.columns.values
                    .sumOf { it.window.items.size },
            )
            assertEquals(1, source.metadataReads)
            reads.close()
            assertNull(reads.state.value.owner)
        }

    @Test fun `old composition callback cannot activate columns after board replacement`() =
        runTest {
            val source = Source()
            val reads = BoardReadSession(source, source, source, backgroundScope)
            reads.open(selection)
            runCurrent()
            val previous = reads.state.value.generation
            reads.open(selection.copy(boardId = 5))
            runCurrent()
            assertFalse(reads.setVisible(setOf(3), previous))
            assertTrue(source.taskQueries.isEmpty())
            assertTrue(reads.setVisible(setOf(3), reads.state.value.generation))
            runCurrent()
            assertEquals(5, source.taskQueries.single().boardId)
            reads.close()
        }

    @Test fun `invalid visibility does not prune or read existing task actors`() =
        runTest {
            val source = Source()
            val reads = BoardReadSession(source, source, source, backgroundScope)
            reads.open(selection)
            runCurrent()
            val token = reads.state.value.generation
            reads.setVisible(setOf(3), token)
            runCurrent()
            val before = reads.state.value.tasks
            assertFalse(reads.setVisible(setOf(51), token))
            assertTrue(runCatching { reads.setVisible((1..9).toSet(), token) }.isFailure)
            assertEquals(before, reads.state.value.tasks)
            assertEquals(1, source.taskQueries.size)
            reads.close()
        }

    @Test fun `noncancellable metadata cannot leak across route and access generation changes`() =
        runTest {
            val source = Source()
            val reads = BoardReadSession(source, source, source, backgroundScope)
            val held = CompletableDeferred<Unit>()
            source.hold = held
            reads.open(selection)
            runCurrent()
            reads.open(selection.copy(boardId = 5))
            runCurrent()
            held.complete(Unit)
            runCurrent()
            assertEquals(
                5,
                reads.state.value.board
                    ?.id,
            )
            assertEquals(listOf(5), source.headerBoards)
            source.collectionOwner.value = owner.copy(accessGeneration = 4)
            runCurrent()
            assertNull(reads.state.value.board)
            assertNull(reads.state.value.owner)
            assertTrue(
                reads.state.value.headers.items
                    .isEmpty(),
            )
            assertTrue(
                reads.state.value.tasks.columns
                    .isEmpty(),
            )
            reads.close()
        }

    @Test fun `refresh retains loaded actors during metadata read and only rereads composed columns`() =
        runTest {
            val source = Source()
            val reads = BoardReadSession(source, source, source, backgroundScope)
            reads.open(selection)
            runCurrent()
            reads.setVisible(setOf(3, 4), reads.state.value.generation)
            runCurrent()
            val before = reads.state.value.tasks
            val held = CompletableDeferred<Unit>()
            source.hold = held
            source.name = "Updated board"
            reads.refresh()
            runCurrent()
            assertEquals(before, reads.state.value.tasks)
            assertEquals(50, reads.state.value.headers.items.size)
            assertEquals(2, source.taskQueries.size)
            held.complete(Unit)
            runCurrent()
            assertEquals(
                "Updated board",
                reads.state.value.board
                    ?.name,
            )
            assertEquals(listOf(3, 4, 3, 4), source.taskQueries.map { it.effectiveColumnId })
            reads.close()
        }

    @Test fun `metadata throttling preserves content and prevents repeated refresh before monotonic deadline`() =
        runTest {
            val source = Source()
            var now = 100L
            val reads = BoardReadSession(source, source, source, backgroundScope) { now }
            reads.open(selection)
            runCurrent()
            source.metadataFailure = AppError.RateLimited(1000)
            reads.refresh()
            runCurrent()
            repeat(100) { reads.refresh() }
            runCurrent()
            assertEquals(2, source.metadataReads)
            assertEquals(50, reads.state.value.headers.items.size)
            assertTrue(reads.state.value.error is AppError.RateLimited)
            source.metadataFailure = null
            now = 1100
            reads.refresh()
            runCurrent()
            assertEquals(3, source.metadataReads)
            assertNull(reads.state.value.error)
            reads.close()
        }

    @Test fun `metadata identity mismatch and embedded tasks are refused before reading any columns`() =
        runTest {
            val source = Source()
            val reads = BoardReadSession(source, source, source, backgroundScope)
            source.wrongIdentity = true
            reads.open(selection)
            runCurrent()
            assertNull(reads.state.value.board)
            assertTrue(reads.state.value.error is AppError.Unexpected)
            assertTrue(source.headerQueries.isEmpty())
            source.wrongIdentity = false
            source.malformed = true
            reads.open(selection)
            runCurrent()
            assertNull(reads.state.value.board)
            assertTrue(reads.state.value.error is AppError.Unexpected)
            assertTrue(source.headerQueries.isEmpty())
            source.malformed = false
            source.metadataFailure = AppError.FeatureDenied("Cloud access unavailable")
            reads.refresh()
            runCurrent()
            assertNull(reads.state.value.board)
            assertTrue(reads.state.value.error is AppError.FeatureDenied)
            reads.close()
        }

    @Test fun `header cooldown also blocks metadata retries until its shared monotonic deadline`() =
        runTest {
            val source = Source()
            var now = 100L
            source.headerFailure = AppError.RateLimited(1000)
            val reads = BoardReadSession(source, source, source, backgroundScope) { now }
            reads.open(selection)
            runCurrent()
            assertEquals(1100L, reads.state.value.retryNotBeforeMillis)
            repeat(100) { reads.refresh() }
            runCurrent()
            assertEquals(1, source.metadataReads)
            assertEquals(1, source.headerQueries.size)
            source.headerFailure = null
            now = 1100
            reads.refresh()
            runCurrent()
            assertEquals(2, source.metadataReads)
            assertEquals(50, reads.state.value.headers.items.size)
            assertNull(reads.state.value.error)
            reads.close()
        }

    @Test fun `task cooldown does not fan out new actor reads or metadata retries`() =
        runTest {
            val source = Source()
            var now = 100L
            val reads = BoardReadSession(source, source, source, backgroundScope) { now }
            reads.open(selection)
            runCurrent()
            source.taskFailure = AppError.RateLimited(1000)
            reads.setVisible(setOf(3), reads.state.value.generation)
            runCurrent()
            assertEquals(1100L, reads.state.value.retryNotBeforeMillis)
            repeat(100) {
                reads.refresh()
                assertFalse(reads.setVisible(setOf(3, 4), reads.state.value.generation))
            }
            runCurrent()
            assertEquals(1, source.metadataReads)
            assertEquals(1, source.taskQueries.size)
            assertEquals(setOf(3), reads.state.value.tasks.columns.keys)
            source.taskFailure = null
            now = 1100
            reads.refresh()
            runCurrent()
            assertEquals(2, source.metadataReads)
            assertEquals(2, source.taskQueries.size)
            assertNull(reads.state.value.error)
            reads.close()
        }

    private inner class Source :
        BoardCatalogRepository,
        BoardColumnPageRepository,
        BoardTaskPageRepository {
        override val collectionOwner = MutableStateFlow<CollectionOwner?>(owner)
        var metadataReads = 0
        val headerQueries = mutableListOf<BoardColumnPageQuery>()
        val headerBoards = mutableListOf<Int>()
        val taskQueries = mutableListOf<BoardTaskPageQuery>()
        var name = "Board"
        var hold: CompletableDeferred<Unit>? = null
        var metadataFailure: AppError? = null
        var malformed = false
        var wrongIdentity = false
        var headerFailure: AppError? = null
        var taskFailure: AppError? = null

        override suspend fun metadata(
            workspaceId: Int,
            boardId: Int,
            expectedOwner: CollectionOwner?,
        ): Outcome<Board> {
            assertEquals(owner, expectedOwner)
            metadataReads++
            val result = metadataFailure?.let { Outcome.Failure(it) } ?: board(workspaceId, boardId)
            val wait = hold
            hold = null
            if (wait != null) withContext(NonCancellable) { wait.await() }
            return result
        }

        private fun board(
            workspaceId: Int,
            boardId: Int,
        ): Outcome.Success<Board> =
            Outcome.Success(
                Board(
                    if (wrongIdentity) boardId + 1 else boardId,
                    workspaceId = workspaceId,
                    name = name,
                    tasks = if (malformed) listOf(KanbanTask(1, boardId, "Unexpected", "details", "Column 1")) else emptyList(),
                ),
            )

        override suspend fun page(
            workspaceId: Int,
            boardId: Int,
            query: BoardColumnPageQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<BoardColumnSummaryPage> {
            headerQueries.add(query)
            headerBoards.add(boardId)
            headerFailure?.let { return Outcome.Failure(it) }
            val rows = (1..50).map { BoardColumnSummary(KanbanColumn(it, boardId, "Column $it", it), 1000, "Column 1") }
            return Outcome.Success(BoardColumnSummaryPage(CollectionPage(rows, "issued", "1", 1000), 1000000, false))
        }

        override suspend fun page(
            workspaceId: Int,
            query: BoardTaskPageQuery,
            expectedOwner: CollectionOwner,
        ): Outcome<BoardTaskSummaryPage> {
            taskQueries.add(query)
            taskFailure?.let { return Outcome.Failure(it) }
            val rows = (1..50).map { windowSummary(it, query.effectiveColumnId).copy(boardId = query.boardId) }
            return Outcome.Success(BoardTaskSummaryPage(CollectionPage(rows, "issued-tasks", "1", 1000), false))
        }

        override suspend fun page(
            workspaceId: Int,
            query: String,
            cursor: String?,
            includeArchived: Boolean,
            anchorBoardId: Int?,
            expectedOwner: CollectionOwner?,
            beforeBoardId: Int?,
        ): Outcome<BoardCatalogPage> = error("A selected board must not enumerate the board catalog.")
    }
}
