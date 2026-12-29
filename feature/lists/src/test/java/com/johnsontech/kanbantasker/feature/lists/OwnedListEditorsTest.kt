package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import com.johnsontech.kanbantasker.core.domain.ListsRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class OwnedListEditorsTest {
    private val owner = CollectionOwner("development", 1, 2, 3)
    private val owners = MutableStateFlow<CollectionOwner?>(owner)
    private val reads = mockk<ListReadRepository>()
    private val writes = mockk<ListWriteRepository>()
    private val legacy = mockk<ListsRepository>()
    private val saved = SavedStateHandle()
    private val state = MutableStateFlow(ListsUiState(workspaceId = 4))

    init {
        every { reads.collectionOwner } returns owners
    }

    @Test fun `opening a summary reads full owned metadata before editing and writes without legacy refresh`() =
        runTest {
            val (controller, environment) = create(backgroundScope)
            runCurrent()
            val full = TaskList(5, 4, "Full name", notes = "Complete notes", sortOrder = 8)
            coEvery { reads.metadata(owner, 4, 5) } returns Outcome.Success(full)
            controller.list(ListEditorAction.OpenEdit(TaskList(5, 4, "Preview", notes = "Short")))
            runCurrent()
            val editor = requireNotNull(state.value.listEditor)
            assertEquals("Complete notes", editor.draft.notes)
            assertEquals(8, editor.draft.sortOrder)
            assertEquals(owner, editor.owner)
            coEvery { writes.saveList(owner, 4, editor.draft) } returns Outcome.Success(full)
            controller.list(ListEditorAction.Save)
            runCurrent()
            assertNull(state.value.listEditor)
            coVerify(exactly = 1) { writes.saveList(owner, 4, editor.draft) }
            coVerify(exactly = 0) { legacy.saveList(any(), any()) }
            assertTrue(environment.owned != null)
        }

    @Test fun `late exact metadata cannot replace a newly opened draft`() =
        runTest {
            val (controller) = create(backgroundScope)
            runCurrent()
            val pending = CompletableDeferred<Outcome<TaskList>>()
            coEvery { reads.metadata(owner, 4, 5) } coAnswers { withContext(NonCancellable) { pending.await() } }
            controller.list(ListEditorAction.OpenEdit(TaskList(5, 4, "Old")))
            runCurrent()
            controller.list(ListEditorAction.OpenCreate)
            pending.complete(Outcome.Success(TaskList(5, 4, "Late")))
            runCurrent()
            assertEquals(
                0,
                state.value.listEditor
                    ?.draft
                    ?.id,
            )
            assertEquals(
                "",
                state.value.listEditor
                    ?.draft
                    ?.name,
            )
        }

    @Test fun `permission denial preserves the existing unsaved draft and cannot save a summary`() =
        runTest {
            val (controller) = create(backgroundScope)
            runCurrent()
            controller.list(ListEditorAction.OpenCreate)
            controller.list(ListEditorAction.ChangeDraft(TaskListDraft(name = "Keep this")))
            coEvery { reads.metadata(owner, 4, 5) } returns Outcome.Failure(AppError.Access("Removed"))
            controller.list(ListEditorAction.OpenEdit(TaskList(5, 4, "Preview")))
            runCurrent()
            assertEquals(
                "Keep this",
                state.value.listEditor
                    ?.draft
                    ?.name,
            )
            assertTrue(state.value.error is AppError.Access)
            coVerify(exactly = 0) { writes.saveList(any(), any(), any()) }
        }

    @Test fun `replacement account clears persisted drafts while same account generation rebinds without losing edits`() =
        runTest {
            val (controller) = create(backgroundScope)
            runCurrent()
            controller.list(ListEditorAction.OpenCreate)
            controller.list(ListEditorAction.ChangeDraft(TaskListDraft(name = "Keep this")))
            owners.value = owner.copy(sessionGeneration = 3)
            runCurrent()
            assertEquals(
                "Keep this",
                state.value.listEditor
                    ?.draft
                    ?.name,
            )
            assertEquals(owners.value, state.value.listEditor?.owner)
            owners.value = owner.copy(accountId = 2)
            runCurrent()
            assertNull(state.value.listEditor)
            assertNull(restoreListEditor(saved))
        }

    @Test fun `restoring the same owner cannot unfreeze a live submission`() =
        runTest {
            val binding = ListEditorOwnerBinding(reads, state, saved, backgroundScope)
            runCurrent()
            state.value =
                state.value.copy(
                    listEditor =
                        ListEditorState(
                            4,
                            TaskListDraft(name = "Pending"),
                            submitting = true,
                            uncertainCreate = true,
                            owner = owner,
                        ),
                )
            binding.restore()
            assertTrue(requireNotNull(state.value.listEditor).submitting)
            assertTrue(requireNotNull(state.value.listEditor).uncertainCreate)
            owners.value = owner.copy(sessionGeneration = 9)
            runCurrent()
            assertTrue(requireNotNull(state.value.listEditor).uncertainCreate)
            assertTrue(!requireNotNull(state.value.listEditor).canSave)
        }

    @Test fun `late metadata from an earlier same account session cannot publish`() =
        runTest {
            val (controller) = create(backgroundScope)
            runCurrent()
            val pending = CompletableDeferred<Outcome<TaskList>>()
            coEvery { reads.metadata(owner, 4, 5) } coAnswers { withContext(NonCancellable) { pending.await() } }
            controller.list(ListEditorAction.OpenEdit(TaskList(5, 4, "Old")))
            runCurrent()
            owners.value = owner.copy(sessionGeneration = 9)
            runCurrent()
            controller.list(ListEditorAction.OpenCreate)
            controller.list(ListEditorAction.ChangeDraft(TaskListDraft(name = "New session draft")))
            pending.complete(Outcome.Success(TaskList(5, 4, "Late metadata")))
            runCurrent()
            assertEquals("New session draft", requireNotNull(state.value.listEditor).draft.name)
            assertEquals(owners.value, requireNotNull(state.value.listEditor).owner)
            assertTrue(!state.value.editorLoading)
        }

    @Test fun `delayed owner snapshot cannot authorize a superseded metadata request`() =
        runTest {
            val (controller) = create(backgroundScope)
            runCurrent()
            val ownerSnapshot = CompletableDeferred<CollectionOwner>()
            every { reads.collectionOwner } returns
                object : Flow<CollectionOwner?> {
                    override suspend fun collect(collector: FlowCollector<CollectionOwner?>) {
                        collector.emit(withContext(NonCancellable) { ownerSnapshot.await() })
                    }
                }
            coEvery { reads.metadata(owner, 4, 5) } returns Outcome.Success(TaskList(5, 4, "Late metadata"))
            controller.list(ListEditorAction.OpenEdit(TaskList(5, 4, "Preview")))
            runCurrent()
            controller.list(ListEditorAction.OpenCreate)
            controller.list(ListEditorAction.ChangeDraft(TaskListDraft(name = "Keep new draft")))
            ownerSnapshot.complete(owner)
            runCurrent()
            assertEquals("Keep new draft", requireNotNull(state.value.listEditor).draft.name)
            assertTrue(!state.value.editorLoading)
        }

    private fun create(scope: CoroutineScope): Pair<OwnedListEditors, ListsEditorEnvironment> {
        val binding = ListEditorOwnerBinding(reads, state, saved, scope)
        val repositories = ListEditorRepositories(reads, writes)
        val access = OwnedListEditorAccess(repositories, { binding.owner }, {})
        val environment = ListsEditorEnvironment(legacy, state, saved, scope, access)
        return OwnedListEditors(environment) to environment
    }
}
