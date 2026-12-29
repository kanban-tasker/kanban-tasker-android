package com.johnsontech.kanbantasker.feature.integrations

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.Priority
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MicrosoftTodoColumnChoicesTest {
    private val repository = mockk<ColumnCatalogRepository>()
    private val owner = MutableStateFlow<CollectionOwner?>(CollectionOwner("local", 1, 1, 1))
    private val column = KanbanColumn(80, 2, "Remote destination", 80)
    private var state = MicrosoftTodoImportDestination(workspaceId = 1, boards = listOf(Board(2, 1, name = "Board")), selectedBoardId = 2)

    init {
        every { repository.collectionOwner } returns owner
        coEvery { repository.page(1, 2, "", null, expectedOwner = any()) } returns
            Outcome.Success(CollectionPage(listOf(column), null, "v1", 1))
        coEvery { repository.detail(1, 2, 80, expectedOwner = any()) } returns Outcome.Success(column)
    }

    @Test fun `column discovery is on demand and exact choice is revalidated before submit`() =
        runTest {
            val choices = choices()
            runCurrent()
            choices.load(1, 2, null)
            coVerify(exactly = 0) { repository.page(any(), any(), any(), any(), expectedOwner = any()) }
            choices.action(MicrosoftTodoColumnAction.Open)
            runCurrent()
            choices.action(MicrosoftTodoColumnAction.Select(80))
            runCurrent()
            assertEquals(column, state.selectedColumn)
            assertFalse(state.columnPickerVisible)
            assertEquals("Remote destination", choices.validate()?.columnName)
            coVerify(exactly = 2) { repository.detail(1, 2, 80, expectedOwner = any()) }
        }

    @Test fun `removal between selection and submit cannot authorize import`() =
        runTest {
            val choices = choices()
            runCurrent()
            choices.action(MicrosoftTodoColumnAction.Open)
            runCurrent()
            choices.action(MicrosoftTodoColumnAction.Select(80))
            runCurrent()
            coEvery { repository.detail(1, 2, 80, expectedOwner = any()) } returns Outcome.Failure(AppError.NotFound())
            assertNull(choices.validate())
            assertNull(state.selectedColumn)
            assertTrue(state.error is AppError.NotFound)
            assertFalse(state.canImport)
        }

    @Test fun `late submit validation after same-account generation replacement is discarded`() =
        runTest {
            val choices = choices()
            runCurrent()
            state = state.copy(columns = listOf(column), selectedColumnName = column.columnName)
            val pending = CompletableDeferred<Outcome<KanbanColumn>>()
            coEvery { repository.detail(1, 2, 80, expectedOwner = any()) } coAnswers { pending.await() }
            val validating = async { choices.validate() }
            runCurrent()
            owner.value = CollectionOwner("local", 1, 2, 1)
            runCurrent()
            pending.complete(Outcome.Success(column))
            assertNull(validating.await())
            assertFalse(state.canImport)
        }

    @Test fun `saved column uses exact named recovery rather than enumerating pages`() =
        runTest {
            val choices = choices()
            runCurrent()
            coEvery { repository.named(1, 2, "Remote destination", expectedOwner = any()) } returns Outcome.Success(column)
            choices.load(1, 2, "Remote destination")
            assertEquals(column, state.selectedColumn)
            coVerify(exactly = 0) { repository.page(any(), any(), any(), any(), expectedOwner = any()) }
        }

    @Test fun `workspace replacement rejects a delayed column selection`() =
        runTest {
            val choices = choices()
            runCurrent()
            choices.action(MicrosoftTodoColumnAction.Open)
            runCurrent()
            val pending = CompletableDeferred<Outcome<KanbanColumn>>()
            coEvery { repository.detail(1, 2, 80, expectedOwner = any()) } coAnswers { pending.await() }
            choices.action(MicrosoftTodoColumnAction.Select(80))
            runCurrent()
            state = state.copy(workspaceId = 7, selectedBoardId = 9, columns = emptyList(), selectedColumnName = null)
            choices.load(7, 9, null)
            pending.complete(Outcome.Success(column))
            runCurrent()
            assertNull(state.selectedColumn)
            assertEquals(7, state.workspaceId)
            assertFalse(state.loadingColumns)
        }

    private fun TestScope.choices() = MicrosoftTodoColumnChoices(repository, backgroundScope, { state }, { state = it(state) })

    @Test fun `options replaced during validation are not silently submitted with old values`() =
        runTest {
            val choices = choices()
            runCurrent()
            state = state.copy(columns = listOf(column), selectedColumnName = column.columnName)
            val pending = CompletableDeferred<Outcome<KanbanColumn>>()
            coEvery { repository.detail(1, 2, 80, expectedOwner = any()) } coAnswers { pending.await() }
            val validating = async { choices.validate() }
            runCurrent()
            state = state.copy(priority = Priority.HIGH)
            pending.complete(Outcome.Success(column))
            assertNull(validating.await())
        }

    @Test fun `repeated activation cannot cancel selection into an indefinite loading state`() =
        runTest {
            val choices = choices()
            runCurrent()
            choices.action(MicrosoftTodoColumnAction.Open)
            runCurrent()
            val pending = CompletableDeferred<Outcome<KanbanColumn>>()
            coEvery { repository.detail(1, 2, 80, expectedOwner = any()) } coAnswers { pending.await() }
            choices.action(MicrosoftTodoColumnAction.Select(80))
            runCurrent()
            choices.action(MicrosoftTodoColumnAction.Select(80))
            runCurrent()
            pending.complete(Outcome.Success(column))
            runCurrent()
            assertEquals(column, state.selectedColumn)
            assertFalse(state.loadingColumns)
            coVerify(exactly = 1) { repository.detail(1, 2, 80, expectedOwner = any()) }
        }
}
