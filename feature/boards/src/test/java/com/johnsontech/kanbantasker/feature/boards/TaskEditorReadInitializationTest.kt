package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskEditorContent
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import com.johnsontech.kanbantasker.core.model.TaskStep
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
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
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorReadInitializationTest {
    private val dispatcher = StandardTestDispatcher()
    private val reads = mockk<TaskEditorRepository>()
    private val mutations = mockk<BoardRepository>()
    private val transfers = mockk<AttachmentTransferRepository>()
    private val session = mockk<SessionRepository>()
    private val lists = mockk<ListReadRepository>()
    private val checklist = mockk<com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository>()
    private val activity = mockk<com.johnsontech.kanbantasker.core.domain.TaskActivityRepository>()
    private val owner = CollectionOwner("test", 17, 1, 1)
    private val context =
        TaskEditorContext(Board(3, workspaceId = 9, name = "Delivery"), listOf(KanbanColumn(1, 3, "To Do", 0)), emptyList())
    private val task =
        KanbanTask(
            41,
            boardId = 3,
            title = "Original",
            category = "To Do",
            steps = listOf(TaskStep(11, 41, "First", false, 0), TaskStep(12, 41, "Second", false, 1)),
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { reads.collectionOwner } returns MutableStateFlow(owner)
        every { transfers.transfers } returns MutableStateFlow<List<AttachmentTransfer>>(emptyList())
        every { session.state } returns
            MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(17, "Tester", "test@example.invalid")))
        coEvery { reads.load(9, 3, null, owner) } returns Outcome.Success(TaskEditorContent(context, null))
        coEvery { reads.load(9, 3, 41, owner) } returns Outcome.Success(TaskEditorContent(context, task))
        coEvery { reads.context(9, 3, owner) } returns Outcome.Success(context)
        coEvery { checklist.page(owner, any()) } returns
            Outcome.Success(
                com.johnsontech.kanbantasker.core.model
                    .TaskChecklistPage(CollectionPage(task.steps, null, "checklist", 2), 0, false),
            )
        coEvery { activity.page(owner, any()) } returns
            Outcome.Success(
                com.johnsontech.kanbantasker.core.model
                    .TaskActivityPage(CollectionPage(emptyList(), null, "activity", 0), false),
            )
        every { lists.collectionOwner } returns MutableStateFlow(owner)
        coEvery { mutations.attachmentPage(owner, any()) } returns
            Outcome.Success(
                TaskAttachmentPage(
                    CollectionPage(emptyList(), null, "attachments", 0),
                    isAnchoredWindow = false,
                ),
            )
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `actual id-based route loads details before accepting edits without a board snapshot refresh`() =
        runTest(dispatcher) {
            val editor = editor()
            editor.open(TaskEditorOpenRequest(9, 3, 41))
            assertTrue(editor.state.value.initializing)
            editor.onAction(TaskEditorAction.ChangeTitle("Must not edit an uninitialized task"))
            assertEquals("", editor.state.value.title)
            dispatcher.scheduler.runCurrent()
            assertEquals("Original", editor.state.value.title)
            assertEquals(listOf(11, 12), editor.state.value.checklistOrder.authoritativeIds)
            assertFalse(editor.state.value.initializing)
            coVerify(exactly = 0) { lists.lists(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { mutations.refreshBoard(any(), any()) }
        }

    @Test
    fun `failed startup does not overwrite restored draft and new scheduling is initialized once`() =
        runTest(dispatcher) {
            val saved = SavedStateHandle()
            val first = editor(saved)
            first.open(TaskEditorOpenRequest(9, 3, null, "To Do"))
            dispatcher.scheduler.runCurrent()
            first.onAction(TaskEditorAction.ChangeTitle("Restored draft"))
            val start = InstantValue(Instant.parse("2026-10-01T16:00:00Z"))
            first.onAction(TaskEditorAction.ChangeStart(start))
            val restored = editor(saved)
            coEvery { reads.load(9, 3, null, owner) } returns Outcome.Failure(AppError.Network("Unavailable"))
            restored.open(TaskEditorOpenRequest(9, 3, null, "To Do", initialStartAt = InstantValue(Instant.parse("2026-10-01T17:00:00Z"))))
            dispatcher.scheduler.runCurrent()
            assertTrue(restored.state.value.initializationFailure is AppError.Network)
            assertFalse(restored.state.value.canSave)
            coEvery { reads.load(9, 3, null, owner) } returns Outcome.Success(TaskEditorContent(context, null))
            restored.retryLoading()
            dispatcher.scheduler.runCurrent()
            assertEquals("Restored draft", restored.state.value.title)
            assertEquals(start, restored.state.value.startAt)
            assertTrue(restored.state.value.canSave)
        }

    @Test
    fun `explicit location access denial clears detail and drafts without a session event`() =
        runTest(dispatcher) {
            val editor = editor()
            editor.open(TaskEditorOpenRequest(9, 3, 41))
            dispatcher.scheduler.runCurrent()
            editor.onAction(TaskEditorAction.ChangeTitle("Protected draft"))
            coEvery { reads.context(9, 3, owner) } returns Outcome.Failure(AppError.Access("No access"))
            editor.onAction(TaskEditorAction.RetryLocation)
            dispatcher.scheduler.runCurrent()
            assertTrue(editor.state.value.initializationFailure is AppError.Access)
            assertNull(editor.state.value.task)
            assertEquals("", editor.state.value.title)
            assertFalse(editor.state.value.canSave)
        }

    private fun editor(saved: SavedStateHandle = SavedStateHandle()) =
        TaskEditorViewModel(
            TaskEditorDependencies(
                mutations,
                transfers,
                session,
                lists,
                mockk(),
                mockk(),
                TaskEditorCatalogDependencies(catalogs.boards, catalogs.columns, catalogs.tags, mockk()),
                checklist,
                activity,
            ),
            reads,
            saved,
        )

    private val catalogs get() = TaskEditorCatalogFixtures(MutableStateFlow(owner), { context }, { listOf(context.board) })
}
