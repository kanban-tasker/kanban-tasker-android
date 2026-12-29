package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.ListConversionRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.ListConversionOperation
import com.johnsontech.kanbantasker.core.model.ListConversionOutcome
import com.johnsontech.kanbantasker.core.model.ListConversionRecovery
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListItem
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OwnedListConversionControllerTest {
    @Test fun `unknown operation reopening and retry only inspect receipts`() =
        runTest {
            val fixture = Fixture(backgroundScope)
            runCurrent()
            fixture.pending = recovery
            fixture.open()
            runCurrent()
            assertEquals(
                recovery,
                fixture.ui.value.conversionEditor
                    ?.recovery,
            )
            assertFalse(requireNotNull(fixture.ui.value.conversionEditor).canSubmit)
            fixture.controller.action(ListConversionAction.Submit)
            fixture.controller.action(ListConversionAction.Retry)
            runCurrent()
            fixture.controller.action(ListConversionAction.Dismiss)
            assertNull(fixture.ui.value.conversionEditor)
            fixture.open()
            runCurrent()
            assertNotNull(
                fixture.ui.value.conversionEditor
                    ?.recovery,
            )
            coVerify(exactly = 1) { fixture.conversions.status(owner, recovery) }
            coVerify(exactly = 0) { fixture.conversions.submit(any(), any()) }
        }

    @Test fun `successful conversion retains exact destination identity after canonical rename`() =
        runTest {
            val fixture = Fixture(backgroundScope)
            runCurrent()
            fixture.open()
            runCurrent()
            fixture.ui.value =
                fixture.ui.value.copy(
                    conversionEditor =
                        requireNotNull(fixture.ui.value.conversionEditor).copy(
                            selectedBoardId = 4,
                            selectedColumnId = 5,
                            selectedColumnName = "Old name",
                            columns = listOf(column.copy(columnName = "Old name")),
                        ),
                )
            fixture.controller.action(ListConversionAction.Submit)
            runCurrent()
            coVerify(exactly = 1) { fixture.conversions.submit(owner, match { it.expectedColumnId == 5 && it.columnName == "Renamed" }) }
            assertNull(fixture.ui.value.conversionEditor)
            assertEquals(1, fixture.confirmations)
        }

    @Test fun `an unreadable marker store fails closed and replacement owner hides recovery`() =
        runTest {
            val fixture = Fixture(backgroundScope)
            runCurrent()
            coEvery { fixture.conversions.pending(any(), any(), any(), any()) } returns Outcome.Failure(AppError.Storage("Cannot read"))
            fixture.open()
            runCurrent()
            assertFalse(requireNotNull(fixture.ui.value.conversionEditor).canSubmit)
            fixture.owners.value = owner.copy(accountId = 8)
            runCurrent()
            assertNull(fixture.ui.value.conversionEditor)
            fixture.open()
            runCurrent()
            assertNull(fixture.ui.value.conversionEditor)
            coVerify(exactly = 1) { fixture.reads.item(owner, 1, 2, 3) }
            coVerify(exactly = 0) { fixture.conversions.submit(any(), any()) }
        }

    private class Fixture(
        scope: CoroutineScope,
    ) {
        val owners = MutableStateFlow<CollectionOwner?>(owner)
        val reads = mockk<ListReadRepository>()
        val writes = mockk<ListWriteRepository>()
        val boards = mockk<BoardCatalogRepository>()
        val columns = mockk<ColumnCatalogRepository>()
        val conversions = mockk<ListConversionRepository>()
        val ui = MutableStateFlow(ListsUiState(workspaceId = 1, loading = false))
        var pending: ListConversionRecovery? = null
        var confirmations = 0
        val controller: OwnedListConversionController

        init {
            every { reads.collectionOwner } returns owners
            every { boards.collectionOwner } returns owners
            every { columns.collectionOwner } returns owners
            coEvery { reads.metadata(owner, 1, 2) } returns Outcome.Success(TaskList(2, 1, "List"))
            coEvery { reads.item(owner, 1, 2, 3) } returns Outcome.Success(item)
            coEvery { boards.metadata(1, 4, owner) } returns Outcome.Success(Board(4, 1, name = "Board"))
            coEvery { columns.detail(1, 4, 5, owner) } returns Outcome.Success(column)
            coEvery { conversions.pending(any(), any(), any(), any()) } answers { Outcome.Success(pending) }
            coEvery { conversions.submit(any(), any()) } returns Outcome.Success(KanbanTask(99, 4, "Task", category = "Renamed"))
            coEvery { conversions.status(owner, recovery) } returns
                Outcome.Success(ListConversionOperation(recovery.operationId, ListConversionOutcome.NOT_FOUND, null))
            controller =
                OwnedListConversionController(
                    ListConversionRepositories(reads, writes, boards, columns, conversions),
                    scope,
                    ListConversionStateStore(ui, ListConversionSavedState(SavedStateHandle())),
                ) { confirmations++ }
        }

        fun open() = controller.action(ListConversionAction.Open(2, item, owner))
    }

    private companion object {
        val owner = CollectionOwner("development", 7, 2, 3)
        val item = TaskListItem(3, 2, "Complete item", notes = "Full notes")
        val column = KanbanColumn(5, 4, "Renamed", 0)
        val recovery =
            ListConversionRecovery("b9f025d7-f27f-4ff5-85a7-d886a58e6e31", "https://api.test", "development", 7, 1, 2, 3, 4, 5, 1)
    }
}
