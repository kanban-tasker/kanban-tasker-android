package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListConversionSelectionReaderTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val lists = mockk<ListReadRepository>()
    private val writes = mockk<ListWriteRepository>()
    private val boards = mockk<BoardCatalogRepository>()
    private val columns = mockk<ColumnCatalogRepository>()
    private val reader = ListConversionSelectionReader(ListConversionRepositories(lists, writes, boards, columns))
    private val target = ListConversionTarget(4, 5, 6, 7, 8)

    init {
        every { lists.collectionOwner } returns owners
        coEvery { lists.metadata(owner, 4, 5) } returns Outcome.Success(TaskList(5, 4, "Source"))
        coEvery { lists.item(owner, 4, 5, 6) } returns Outcome.Success(TaskListItem(6, 5, "Full item", notes = "Complete detail"))
        coEvery { boards.metadata(4, 7, owner) } returns Outcome.Success(Board(7, 4, name = "Destination"))
        coEvery { columns.detail(4, 7, 8, owner) } returns Outcome.Success(KanbanColumn(8, 7, "Open", 0))
    }

    @Test fun `complete exact records retain initiating owner and do not create or refresh a whole board`() =
        runTest {
            val result = reader.read(owner, target) as Outcome.Success
            assertEquals("Complete detail", result.value.item.notes)
            assertEquals(7, result.value.board.id)
            assertEquals(8, result.value.column.id)
            coVerify(exactly = 1) { lists.metadata(owner, 4, 5) }
            coVerify(exactly = 1) { lists.item(owner, 4, 5, 6) }
            coVerify(exactly = 1) { boards.metadata(4, 7, owner) }
            coVerify(exactly = 1) { columns.detail(4, 7, 8, owner) }
            coVerify(exactly = 0) { writes.convert(any(), any()) }
        }

    @Test fun `wrong source parent is denied before destination reads`() =
        runTest {
            coEvery { lists.item(owner, 4, 5, 6) } returns Outcome.Success(TaskListItem(6, 999, "Foreign"))
            val result = reader.read(owner, target)
            assertTrue(result is Outcome.Failure && result.error is AppError.NotFound)
            coVerify(exactly = 0) { boards.metadata(any(), any(), any()) }
        }

    @Test fun `wrong workspace or removed column cannot become an accepted destination`() =
        runTest {
            coEvery { boards.metadata(4, 7, owner) } returns Outcome.Success(Board(7, 999, name = "Foreign"))
            assertTrue(reader.read(owner, target) is Outcome.Failure)
            coEvery { boards.metadata(4, 7, owner) } returns Outcome.Success(Board(7, 4, name = "Destination"))
            coEvery { columns.detail(4, 7, 8, owner) } returns Outcome.Failure(AppError.NotFound())
            assertTrue(reader.read(owner, target) is Outcome.Failure)
            coVerify(exactly = 0) { writes.convert(any(), any()) }
        }

    @Test fun `same account session replacement before dispatch prevents all reads`() =
        runTest {
            owners.value = owner.copy(sessionGeneration = 9)
            assertTrue(reader.read(owner, target) is Outcome.Failure)
            coVerify(exactly = 0) { lists.metadata(any(), any(), any()) }
        }

    @Test fun `account replacement during final read rejects successful old response`() =
        runTest {
            coEvery { columns.detail(4, 7, 8, owner) } answers {
                owners.value = owner.copy(accountId = 2)
                Outcome.Success(KanbanColumn(8, 7, "Open", 0))
            }
            assertTrue(reader.read(owner, target) is Outcome.Failure)
            coVerify(exactly = 0) { writes.convert(any(), any()) }
        }
}
