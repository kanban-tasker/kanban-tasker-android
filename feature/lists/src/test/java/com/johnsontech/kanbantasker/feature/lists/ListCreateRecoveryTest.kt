package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListCreateRecoveryTest {
    private val repository = mockk<ListsRepository>()
    private val saved = SavedStateHandle()

    @Test fun `list create is marked synchronously and unknown completion survives restoration without resend`() =
        runTest {
            val state = MutableStateFlow(ListsUiState(workspaceId = 4, listEditor = ListEditorState(4, TaskListDraft(name = "Draft"))))
            val environment = ListsEditorEnvironment(repository, state, saved, backgroundScope)
            coEvery { repository.saveList(4, any()) } returns Outcome.Failure(AppError.Network("Response lost"))
            handleListEditorAction(ListEditorAction.Save, 4, environment)
            handleListEditorAction(ListEditorAction.Save, 4, environment)
            assertTrue(requireNotNull(restoreListEditor(saved)).uncertainCreate)
            assertTrue(requireNotNull(state.value.listEditor).submitting)
            runCurrent()
            assertFalse(requireNotNull(state.value.listEditor).submitting)
            assertTrue(requireNotNull(state.value.listEditor).uncertainCreate)
            state.value = state.value.copy(listEditor = restoreListEditor(saved))
            handleListEditorAction(ListEditorAction.Retry, 4, environment)
            runCurrent()
            coVerify(exactly = 1) { repository.saveList(4, any()) }
        }

    @Test fun `item create cannot resend after an uncertain response or process recreation`() =
        runTest {
            val editor = ListItemEditorState(4, TaskListItemDraft(listId = 5, title = "Draft"))
            val state = MutableStateFlow(ListsUiState(workspaceId = 4, itemEditor = editor))
            val environment = ListsEditorEnvironment(repository, state, saved, backgroundScope)
            coEvery { repository.saveItem(4, any()) } returns Outcome.Failure(AppError.Unexpected("Response unknown"))
            handleListItemEditorAction(ListItemEditorAction.Save, 4, environment)
            handleListItemEditorAction(ListItemEditorAction.Save, 4, environment)
            assertTrue(requireNotNull(restoreItemEditor(saved)).uncertainCreate)
            runCurrent()
            state.value = state.value.copy(itemEditor = restoreItemEditor(saved))
            handleListItemEditorAction(ListItemEditorAction.Retry, 4, environment)
            runCurrent()
            assertTrue(requireNotNull(state.value.itemEditor).uncertainCreate)
            coVerify(exactly = 1) { repository.saveItem(4, any()) }
        }

    @Test fun `post dispatch authority failure is not proof that create never completed`() =
        runTest {
            for (failure in listOf(AppError.Authentication("Owner changed"), AppError.Access("Access changed"))) {
                val editor = ListItemEditorState(4, TaskListItemDraft(listId = 5, title = "Draft"))
                val state = MutableStateFlow(ListsUiState(workspaceId = 4, itemEditor = editor))
                val environment = ListsEditorEnvironment(repository, state, saved, backgroundScope)
                coEvery { repository.saveItem(4, any()) } returns Outcome.Failure(failure)
                handleListItemEditorAction(ListItemEditorAction.Save, 4, environment)
                runCurrent()
                assertTrue(requireNotNull(state.value.itemEditor).uncertainCreate)
            }
        }

    @Test fun `known precondition denial leaves create retry available`() =
        runTest {
            val editor = ListItemEditorState(4, TaskListItemDraft(listId = 5, title = "Draft"))
            val state = MutableStateFlow(ListsUiState(workspaceId = 4, itemEditor = editor))
            val environment = ListsEditorEnvironment(repository, state, saved, backgroundScope)
            coEvery { repository.saveItem(4, any()) } returns Outcome.Failure(AppError.Validation("Invalid input"))
            handleListItemEditorAction(ListItemEditorAction.Save, 4, environment)
            runCurrent()
            assertFalse(requireNotNull(state.value.itemEditor).uncertainCreate)
            handleListItemEditorAction(ListItemEditorAction.Retry, 4, environment)
            runCurrent()
            coVerify(exactly = 2) { repository.saveItem(4, any()) }
        }
}
