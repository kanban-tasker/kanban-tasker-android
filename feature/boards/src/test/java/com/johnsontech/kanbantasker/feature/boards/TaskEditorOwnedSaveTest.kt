package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.TaskActivityRepository
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskActivityPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskChecklistPage
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskEditorContent
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class TaskEditorOwnedSaveTest {
    private val dispatcher = StandardTestDispatcher()
    private val owner = CollectionOwner("test", 17, 1, 1)
    private val owners = MutableStateFlow(owner)
    private val board = Board(3, workspaceId = 9, name = "Delivery")
    private val mutations = mockk<BoardRepository>()
    private val reads = mockk<TaskEditorRepository>()
    private val transfers = mockk<AttachmentTransferRepository>()
    private val session = mockk<SessionRepository>()
    private val lists = mockk<ListReadRepository>()
    private val checklist = mockk<TaskChecklistRepository>()
    private val activity = mockk<TaskActivityRepository>()
    private val signals = mockk<TaskMutationSignals>()
    private var attempts = 0
    private var response: Outcome<KanbanTask> = Outcome.Failure(AppError.Conflict("Unknown acknowledgement", "task_save_uncertain"))
    private var held: CompletableDeferred<Outcome<KanbanTask>>? = null

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { reads.collectionOwner } returns owners
        every { transfers.transfers } returns MutableStateFlow(emptyList())
        every { session.state } returns
            MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(17, "Tester", "test@example.invalid")))
        every { lists.collectionOwner } returns owners
        every { signals.events } returns emptyFlow()
        coEvery { signals.publish(any()) } returns Unit
        coEvery { reads.load(9, 3, null, owner) } returns Outcome.Success(TaskEditorContent(TaskEditorContext(board), null))
        coEvery { reads.load(9, 3, 42, owner) } returns
            Outcome.Success(TaskEditorContent(TaskEditorContext(board), KanbanTask(42, 3, "Sent draft", category = "To Do")))
        coEvery { checklist.page(owner, any()) } returns
            Outcome.Success(TaskChecklistPage(CollectionPage(emptyList(), null, "steps", 0), 0, false))
        coEvery { activity.page(owner, any()) } returns
            Outcome.Success(TaskActivityPage(CollectionPage(emptyList(), null, "activity", 0), false))
        coEvery { mutations.attachmentPage(owner, any()) } returns
            Outcome.Success(TaskAttachmentPage(CollectionPage(emptyList(), null, "attachments", 0), false))
        coEvery { mutations.saveOwnedTask(9, any(), owner, any()) } coAnswers {
            assertTrue(arg<() -> Boolean>(3).invoke())
            attempts += 1
            held?.await() ?: response
        }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `precise editor baseline survives a move conflict without automatic retry`() =
        runTest(dispatcher) {
            val timestamp = "2026-10-09T18:01:00.1234567+00:00"
            val task = KanbanTask(42, 3, "Original", category = "To Do", updatedAt = timestamp)
            val conflict = AppError.Conflict("Refresh before changing its location.", "task_move_conflict")
            coEvery { reads.load(9, 3, 42, owner) } returns Outcome.Success(TaskEditorContent(TaskEditorContext(board), task))
            var submitted: TaskDraft? = null
            coEvery { mutations.saveOwnedTask(9, any(), owner, any()) } coAnswers {
                submitted = arg(1)
                attempts += 1
                Outcome.Failure(conflict)
            }
            val viewModel = editor(SavedStateHandle())
            viewModel.open(TaskEditorOpenRequest(9, 3, 42))
            advanceUntilIdle()
            viewModel.onAction(TaskEditorAction.ChangeTitle("Retained draft"))
            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()

            assertEquals(timestamp, submitted?.updatedAt)
            assertEquals("Retained draft", submitted?.title)
            assertEquals(conflict, viewModel.state.value.failure)
            assertEquals("Retained draft", viewModel.state.value.title)
            assertEquals("To Do", viewModel.state.value.category)
            assertFalse(viewModel.state.value.saved)
            assertFalse(viewModel.state.value.saving)
            assertEquals(1, attempts)
        }

    @Test
    fun `selecting the current board closes the picker and preserves editable draft`() =
        runTest(dispatcher) {
            val viewModel = editor(SavedStateHandle())
            open(viewModel)
            viewModel.onAction(TaskEditorAction.ChangeTitle("Keep this draft"))
            val category = viewModel.state.value.category
            val proof = viewModel.state.value.catalogs.categoryProof
            viewModel.onAction(TaskEditorAction.Catalog(TaskEditorCatalogAction.Open(TaskEditorCatalogSheet.BOARD)))
            advanceUntilIdle()
            val window = viewModel.state.value.catalogs.boards
            viewModel.onAction(TaskEditorAction.Catalog(TaskEditorCatalogAction.Pick(3, window.readerGeneration, window.publication)))
            advanceUntilIdle()
            assertFalse(viewModel.state.value.catalogs.loading)
            assertNull(viewModel.state.value.catalogs.sheet)
            assertTrue(viewModel.state.value.canSave)
            assertEquals("Keep this draft", viewModel.state.value.title)
            assertEquals(category, viewModel.state.value.category)
            assertEquals(proof, viewModel.state.value.catalogs.categoryProof)
        }

    @Test
    fun `uncertain task save retains draft and blocks replay after recreation`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            val editor = editor(saved)
            open(editor)
            editor.onAction(TaskEditorAction.ChangeTitle("Keep my draft"))
            editor.onAction(TaskEditorAction.Save)
            advanceUntilIdle()
            assertEquals(1, attempts)
            assertTrue(editor.state.value.saveUncertain)
            assertNull(editor.state.value.retryAction)
            assertFalse(editor.state.value.canSave)
            editor.onAction(TaskEditorAction.Save)
            advanceUntilIdle()
            assertEquals(1, attempts)
            val restored = editor(saved)
            open(restored)
            assertEquals("Keep my draft", restored.state.value.title)
            assertTrue(restored.state.value.saveUncertain)
            restored.onAction(TaskEditorAction.Save)
            advanceUntilIdle()
            assertEquals(1, attempts)
        }

    @Test
    fun `known receipt preserves newer draft and acknowledged identity across recreation`() =
        runTest(dispatcher) {
            val pending = CompletableDeferred<Outcome<KanbanTask>>()
            held = pending
            val saved = SavedStateHandle()
            val editor = editor(saved)
            open(editor)
            editor.onAction(TaskEditorAction.ChangeTitle("Sent draft"))
            editor.onAction(TaskEditorAction.Save)
            dispatcher.scheduler.runCurrent()
            assertTrue(editor.state.value.saving)
            editor.onAction(TaskEditorAction.ChangeTitle("Newer draft"))
            pending.complete(Outcome.Success(KanbanTask(42, 3, "Sent draft", category = "To Do")))
            advanceUntilIdle()
            assertEquals("Newer draft", editor.state.value.title)
            assertEquals(42, editor.state.value.taskId)
            assertFalse(editor.state.value.saved)
            assertFalse(editor.state.value.saveUncertain)
            val restored = editor(saved)
            open(restored)
            assertEquals(42, restored.state.value.taskId)
            assertEquals("Newer draft", restored.state.value.title)
            assertFalse(restored.state.value.saved)
            assertTrue(restored.state.value.hasUnsavedTaskChanges)
            assertEquals(1, attempts)
        }

    private fun open(editor: TaskEditorViewModel) {
        editor.open(TaskEditorOpenRequest(9, 3, null, initialCategory = "To Do"))
        dispatcher.scheduler.runCurrent()
    }

    @Test
    fun `a recreated editor does not restore a route matching draft into another account`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            val original = editor(saved)
            open(original)
            original.onAction(TaskEditorAction.ChangeTitle("Private account draft"))
            val lifecycle = androidx.lifecycle.ViewModelStore()
            lifecycle.put("original", original)
            lifecycle.clear()
            val replacement = owner.copy(accountId = 23)
            val nextOwners = MutableStateFlow(replacement)
            every { reads.collectionOwner } returns nextOwners
            coEvery { reads.load(9, 3, null, replacement) } returns
                Outcome.Success(TaskEditorContent(TaskEditorContext(board), null))
            val catalogs =
                TaskEditorCatalogFixtures(
                    nextOwners,
                    { TaskEditorContext(board, listOf(KanbanColumn(1, 3, "To Do", 0))) },
                    { listOf(board) },
                )
            val next =
                TaskEditorViewModel(
                    TaskEditorDependencies(
                        mutations,
                        transfers,
                        session,
                        lists,
                        mockk(),
                        signals,
                        TaskEditorCatalogDependencies(catalogs.boards, catalogs.columns, catalogs.tags, mockk()),
                        checklist,
                        activity,
                    ),
                    reads,
                    saved,
                )
            open(next)
            assertEquals("", next.state.value.title)
            assertNull(next.state.value.editingStepId)
        }

    private fun editor(saved: SavedStateHandle): TaskEditorViewModel {
        val catalogs =
            TaskEditorCatalogFixtures(owners, { TaskEditorContext(board, listOf(KanbanColumn(1, 3, "To Do", 0))) }, { listOf(board) })
        return TaskEditorViewModel(
            TaskEditorDependencies(
                mutations,
                transfers,
                session,
                lists,
                mockk(),
                signals,
                TaskEditorCatalogDependencies(catalogs.boards, catalogs.columns, catalogs.tags, mockk()),
                checklist,
                activity,
            ),
            reads,
            saved,
        )
    }
}
