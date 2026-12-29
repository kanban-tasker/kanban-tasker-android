package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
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

@OptIn(ExperimentalCoroutinesApi::class)
class ListConversionChoicesTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val lists = mockk<ListReadRepository>()
    private val writes = mockk<ListWriteRepository>()
    private val boards = mockk<BoardCatalogRepository>()
    private val columns = mockk<ColumnCatalogRepository>()
    private val repositories = ListConversionRepositories(lists, writes, boards, columns)
    private val board = Board(7, 4, name = "Complete board", notes = "Full metadata")
    private val column = KanbanColumn(8, 7, "Open", 0)

    init {
        every { lists.collectionOwner } returns owners
        every { boards.collectionOwner } returns owners
        every { columns.collectionOwner } returns owners
        coEvery { boards.page(4, "", null, false, null, owner) } returns
            Outcome.Success(BoardCatalogPage(CollectionPage(listOf(BoardCatalogItem(7, 4, "Preview", "Short")), null, "v1", 90)))
        coEvery { boards.metadata(4, 7, owner) } returns Outcome.Success(board)
        coEvery { columns.page(4, 7, "", null, owner) } returns Outcome.Success(CollectionPage(listOf(column), null, "v1", 80))
        coEvery { columns.detail(4, 7, 8, owner) } returns Outcome.Success(column)
    }

    @Test fun `stale initiating owner cannot open a picker already observing replacement account`() =
        runTest {
            val choices = ListConversionChoices(repositories, backgroundScope)
            runCurrent()
            owners.value = owner.copy(accountId = 2)
            runCurrent()
            choices.begin(owner, 4)
            choices.showBoards()
            runCurrent()
            assertTrue(choices.boardState.value.error is AppError.Authentication)
            coVerify(exactly = 0) { boards.page(any(), any(), any(), any(), any(), any()) }
        }

    @Test fun `destination discovery starts only when opened and selection fetches full exact metadata`() =
        runTest {
            val choices = ListConversionChoices(repositories, backgroundScope)
            runCurrent()
            choices.begin(owner, 4)
            runCurrent()
            coVerify(exactly = 0) { boards.page(any(), any(), any(), any(), any(), any()) }
            choices.showBoards()
            runCurrent()
            assertEquals(90, choices.boardState.value.totalCount)
            choices.selectBoard(7)
            runCurrent()
            assertEquals(board, choices.state.value.board)
            choices.showColumns()
            runCurrent()
            assertEquals(80, choices.columnState.value.totalCount)
            choices.selectColumn(8)
            runCurrent()
            assertEquals(column, choices.state.value.column)
            assertEquals(ListConversionPicker.NONE, choices.state.value.picker)
            coVerify(exactly = 0) { writes.convert(any(), any()) }
        }

    @Test fun `removed board selection retains the previous destination without accepting a stale catalog row`() =
        runTest {
            val choices = ListConversionChoices(repositories, backgroundScope)
            runCurrent()
            choices.begin(owner, 4)
            choices.showBoards()
            runCurrent()
            choices.selectBoard(7)
            runCurrent()
            choices.showBoards()
            runCurrent()
            coEvery { boards.metadata(4, 7, owner) } returns Outcome.Failure(AppError.NotFound())
            choices.selectBoard(7)
            runCurrent()
            assertEquals(board, choices.state.value.board)
            assertTrue(choices.state.value.failure is AppError.NotFound)
            assertFalse(choices.state.value.loading)
        }

    @Test fun `same-account replacement rejects metadata after cancellation is ignored`() =
        runTest {
            val pending = CompletableDeferred<Outcome<Board>>()
            coEvery { boards.metadata(4, 7, owner) } coAnswers { withContext(NonCancellable) { pending.await() } }
            val choices = ListConversionChoices(repositories, backgroundScope)
            runCurrent()
            choices.begin(owner, 4)
            choices.showBoards()
            runCurrent()
            choices.selectBoard(7)
            runCurrent()
            owners.value = owner.copy(sessionGeneration = 9)
            runCurrent()
            pending.complete(Outcome.Success(board))
            runCurrent()
            assertNull(choices.state.value.owner)
            assertNull(choices.state.value.board)
            assertFalse(choices.state.value.loading)
        }

    @Test fun `archived or wrong-parent column cannot be accepted from a previously visible row`() =
        runTest {
            val choices = ListConversionChoices(repositories, backgroundScope)
            runCurrent()
            choices.begin(owner, 4)
            choices.showBoards()
            runCurrent()
            choices.selectBoard(7)
            runCurrent()
            choices.showColumns()
            runCurrent()
            coEvery { columns.detail(4, 7, 8, owner) } returns Outcome.Success(column.copy(boardId = 999))
            choices.selectColumn(8)
            runCurrent()
            assertNull(choices.state.value.column)
            assertTrue(choices.state.value.failure is AppError.NotFound)
            coEvery { columns.detail(4, 7, 8, owner) } returns Outcome.Success(column.copy(isArchive = true))
            choices.selectColumn(8)
            runCurrent()
            assertNull(choices.state.value.column)
        }

    @Test fun `actual conversion board actions publish the real viewport without changing selected scalar`() =
        runTest {
            val choices = ListConversionChoices(repositories, backgroundScope)
            runCurrent()
            choices.begin(owner, 4)
            choices.showBoards()
            runCurrent()
            val rendered = choices.boardState.value
            choices.boardActions.observe(
                com.johnsontech.kanbantasker.core.ui.BoardChoiceViewport(
                    7,
                    17,
                    rendered.readerGeneration,
                    rendered.publication,
                ),
            )
            assertEquals(
                17,
                choices.boardState.value.viewport
                    ?.offset,
            )
            choices.boardActions.loadEarlier()
            runCurrent()
            assertEquals(rendered.items, choices.boardState.value.items)
            choices.selectBoard(7)
            runCurrent()
            assertEquals(board, choices.state.value.board)
            assertNull(choices.state.value.column)
        }
}
