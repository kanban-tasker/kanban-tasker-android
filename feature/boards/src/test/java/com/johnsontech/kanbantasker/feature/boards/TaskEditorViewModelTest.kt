package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.TaskChecklistOrderRepository
import com.johnsontech.kanbantasker.core.domain.TaskEditorRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignal
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.LocalContentSelection
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskEditorContent
import com.johnsontech.kanbantasker.core.model.TaskEditorContext
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskTag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
import java.time.Instant
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class TaskEditorViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repositories = mutableMapOf<TaskEditorViewModel, FakeBoardRepository>()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `save publishes edited draft and closes only after success`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val viewModel = taskEditor(repository)
            val due = InstantValue(Instant.parse("2026-08-03T16:30:00Z"))

            viewModel.open(9, snapshot(), 41, null)
            viewModel.onAction(TaskEditorAction.ChangeTitle("Updated"))
            viewModel.onAction(TaskEditorAction.ChangeDue(due))
            viewModel.onAction(TaskEditorAction.Save)

            assertTrue(viewModel.state.value.saving)
            assertFalse(viewModel.state.value.saved)
            advanceUntilIdle()

            assertEquals("Updated", repository.savedDraft?.title)
            assertEquals(due, repository.savedDraft?.dueAt)
            assertTrue(viewModel.state.value.saved)
            assertFalse(viewModel.state.value.saving)
        }

    @Test
    fun `new task save keeps route identity while adopting the server task id`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository(createdTaskId = 73)
            val viewModel = taskEditor(repository)

            viewModel.open(9, snapshot(), null, "To Do")
            assertNull(viewModel.state.value.requestedTaskId)
            assertNull(viewModel.state.value.taskId)

            viewModel.onAction(TaskEditorAction.ChangeTitle("Created task"))
            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()

            assertNull(viewModel.state.value.requestedTaskId)
            assertEquals(73, viewModel.state.value.taskId)
            assertEquals(
                73,
                viewModel.state.value.task
                    ?.id,
            )
            assertTrue(viewModel.state.value.saved)
            assertFalse(viewModel.state.value.saving)
        }

    @Test
    fun `closing editor clears route and draft state`() =
        runTest(dispatcher) {
            val viewModel = taskEditor(FakeBoardRepository())

            viewModel.open(9, snapshot(), null, "To Do")
            viewModel.onAction(TaskEditorAction.ChangeTitle("Unsaved draft"))

            viewModel.close()

            assertEquals(TaskEditorUiState(), viewModel.state.value)
        }

    @Test
    fun `process recreation restores the matching user draft without transient operation state`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val first = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            val due = InstantValue(Instant.parse("2026-08-07T14:30:00Z"))

            first.open(9, snapshot(), null, "To Do")
            first.onAction(TaskEditorAction.ChangeTitle("Restored title"))
            first.onAction(TaskEditorAction.ChangeDescription("Restored description"))
            first.onAction(TaskEditorAction.ChangeTags("Release, Legacy"))
            first.onAction(TaskEditorAction.SelectPriority(Priority.HIGH))
            first.onAction(TaskEditorAction.ChangeDue(due))
            first.onAction(TaskEditorAction.ChangeNewStepTitle("Draft checklist item"))
            first.onAction(TaskEditorAction.ChangeNewComment("Draft comment"))

            val restored = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            restored.open(9, snapshot(), null, "To Do")

            assertEquals("Restored title", restored.state.value.title)
            assertEquals("Restored description", restored.state.value.description)
            assertEquals(listOf("Release", "Legacy"), restored.state.value.selectedTagNames)
            assertEquals(Priority.HIGH, restored.state.value.priority)
            assertEquals(due, restored.state.value.dueAt)
            assertEquals("Draft checklist item", restored.state.value.newStepTitle)
            assertEquals("Draft comment", restored.state.value.newComment)
            assertFalse(restored.state.value.saving)
            assertFalse(restored.state.value.lifecycleBusy)
            assertFalse(restored.state.value.saved)
            assertFalse(restored.state.value.closeRequested)
            assertNull(restored.state.value.failure)
            assertNull(restored.state.value.retryAction)
        }

    @Test
    fun `restored draft is ignored for a different navigation route and close removes it`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val first = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            first.open(9, snapshot(), null, "To Do")
            first.onAction(TaskEditorAction.ChangeTitle("Route-owned draft"))

            val otherRoute = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            otherRoute.open(10, snapshot().copy(board = Board(id = 4, workspaceId = 10, name = "Other")), null, "To Do")
            assertEquals("", otherRoute.state.value.title)

            otherRoute.onAction(TaskEditorAction.ChangeTitle("Discard me"))
            otherRoute.close()
            val afterClose = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            afterClose.open(10, snapshot().copy(board = Board(id = 4, workspaceId = 10, name = "Other")), null, "To Do")
            assertEquals("", afterClose.state.value.title)
        }

    @Test
    fun `editor close used by logout clears the persisted account draft`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val signedInEditor = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            signedInEditor.open(9, snapshot(), null, "To Do")
            signedInEditor.onAction(TaskEditorAction.ChangeTitle("Account-scoped draft"))

            signedInEditor.close()

            val nextAccountEditor = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            nextAccountEditor.open(9, snapshot(), null, "To Do")
            assertEquals("", nextAccountEditor.state.value.title)
        }

    @Test
    fun `process recreation does not replay successful save navigation state`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val first = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            first.open(9, snapshot(), null, "To Do")
            first.onAction(TaskEditorAction.ChangeTitle("Confirmed task"))
            first.onAction(TaskEditorAction.Save)
            advanceUntilIdle()
            assertTrue(first.state.value.saved)

            val restored = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            restored.open(9, snapshot().copy(tasks = listOf(requireNotNull(first.state.value.task))), null, "To Do")

            assertEquals("Confirmed task", restored.state.value.title)
            assertEquals(first.state.value.taskId, restored.state.value.taskId)
            assertFalse(restored.state.value.saved)
            assertFalse(restored.state.value.closeRequested)
        }

    @Test
    fun `tag selection preserves unknown legacy names until explicitly removed`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val viewModel = taskEditor(repository)
            val snapshot =
                snapshot().copy(
                    tasks = snapshot().tasks.map { it.copy(tags = "Release, Legacy,release") },
                    tags =
                        listOf(
                            TaskTag(1, 9, "Release", colorHex = "#2563EB"),
                            TaskTag(2, 9, "Android", colorHex = "#22C55E"),
                        ),
                )

            viewModel.open(9, snapshot, 41, null)

            assertEquals(listOf("Release", "Legacy"), viewModel.state.value.selectedTagNames)
            viewModel.onAction(TaskEditorAction.ToggleTagSelection("Android"))
            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()

            assertEquals("Release, Legacy, Android", repository.savedDraft?.tags)

            viewModel.onAction(TaskEditorAction.RemoveTag("legacy"))
            assertEquals(listOf("Release", "Android"), viewModel.state.value.selectedTagNames)
        }

    @Test
    fun `task limit failure stays typed with draft intact and retries the save`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val denied = AppError.FeatureDenied("Upgrade to create another task.", "max_tasks", "limited")
            repository.saveFailure = denied
            val viewModel = taskEditor(repository)

            viewModel.open(9, snapshot(), null, "To Do")
            viewModel.onAction(TaskEditorAction.ChangeTitle("Retained draft"))
            viewModel.onAction(TaskEditorAction.ChangeTags("Release, Legacy"))
            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()

            assertEquals(denied, viewModel.state.value.failure)
            assertEquals("Retained draft", viewModel.state.value.title)
            assertEquals(listOf("Release", "Legacy"), viewModel.state.value.selectedTagNames)
            assertFalse(viewModel.state.value.saved)

            viewModel.onAction(TaskEditorAction.ChangeDescription("Still editing"))
            assertEquals(denied, viewModel.state.value.failure)
            repository.saveFailure = null
            viewModel.onAction(TaskEditorAction.RetryFailure)
            advanceUntilIdle()

            assertEquals(2, repository.saveAttempts)
            assertNull(viewModel.state.value.failure)
            assertTrue(viewModel.state.value.saved)
        }

    @Test
    fun `attachment billing unavailable failure remains typed and retryable`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val transfers = FakeAttachmentTransferRepository()
            val denied = AppError.FeatureDenied("Verification failed.", "attachments", "unavailable")
            transfers.stageResult = Outcome.Failure(denied)
            val viewModel = taskEditor(repository, transfers)

            viewModel.open(9, snapshot(), 41, null)
            viewModel.onAction(TaskEditorAction.SelectAttachments(listOf("content://document/1")))
            advanceUntilIdle()

            assertEquals(denied, viewModel.state.value.failure)
            assertEquals(
                listOf("content://document/1"),
                (viewModel.state.value.retryAction as TaskEditorAction.SelectAttachments).contentUris,
            )

            transfers.stageResult = Outcome.Success("upload-1")
            viewModel.onAction(TaskEditorAction.RetryFailure)
            advanceUntilIdle()

            assertEquals(2, transfers.stageAttempts)
            assertNull(viewModel.state.value.failure)
        }

    @Test
    fun `checklist mutation uses current task and updates immutable state`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val viewModel = taskEditor(repository)

            viewModel.open(9, snapshot(), 41, null)
            viewModel.onAction(TaskEditorAction.ChangeNewStepTitle("Verify release"))
            viewModel.onAction(TaskEditorAction.AddStep)
            advanceUntilIdle()

            assertEquals(41, repository.savedStep?.taskId)
            assertEquals("Verify release", repository.savedStep?.title)
            assertEquals(
                listOf("Verify release"),
                viewModel.state.value.task
                    ?.let {
                        viewModel.state.value.checklistCatalog.items
                            .map(TaskStep::title)
                    },
            )
            assertEquals("", viewModel.state.value.newStepTitle)
        }

    @Test
    fun `activity edit and delete are limited to the signed in author`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val viewModel = taskEditor(repository)
            val activity =
                TaskActivityEntry(
                    id = 17,
                    taskId = 41,
                    authorUserProfileId = 1,
                    authorDisplayName = "Tester",
                    body = "Original comment",
                    createdAt = InstantValue(Instant.EPOCH),
                )

            viewModel.open(9, snapshot(activity), 41, null)
            val editWindow = viewModel.state.value.activityCatalog
            viewModel.onAction(TaskEditorAction.BeginActivityEdit(activity, editWindow.identity, editWindow.publication))
            viewModel.onAction(TaskEditorAction.ChangeActivityEditBody("Edited comment"))
            viewModel.onAction(TaskEditorAction.SaveActivityEdit)
            advanceUntilIdle()

            assertEquals(
                "Edited comment",
                viewModel.state.value.task
                    ?.activityEntries
                    ?.single()
                    ?.body,
            )

            val deleteWindow = viewModel.state.value.activityCatalog
            viewModel.onAction(TaskEditorAction.DeleteActivity(activity.id, deleteWindow.identity, deleteWindow.publication))
            advanceUntilIdle()

            assertTrue(
                viewModel.state.value.task
                    ?.activityEntries
                    ?.isEmpty() == true,
            )
        }

    @Test
    fun `editor category copy and delete use existing authoritative contracts`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val viewModel = taskEditor(repository)

            viewModel.open(9, snapshot(), 41, null)
            advanceUntilIdle()

            val doing =
                viewModel.state.value.columnOptions
                    .single { it.name == "Doing" }
            viewModel.onAction(TaskEditorAction.SelectCategory(doing))
            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()
            assertEquals("Doing", repository.savedDraft?.category)

            viewModel.onAction(TaskEditorAction.ListCopy(TaskEditorListCopyAction.Open(viewModel.state.value.listCopy.window)))
            advanceUntilIdle()
            viewModel.onAction(TaskEditorAction.ListCopy(TaskEditorListCopyAction.Copy(viewModel.state.value.listCopy.window, 12)))
            advanceUntilIdle()
            assertEquals(Triple(9, 12, 41), repository.copyRequest)
            assertEquals("Copied to Inbox.", viewModel.state.value.operationMessage)

            viewModel.onAction(TaskEditorAction.DeleteTask)
            advanceUntilIdle()
            assertEquals(41, repository.deletedTaskId)
            assertTrue(viewModel.state.value.closeRequested)
        }

    @Test
    fun `typed scheduling selections publish canonical wire values`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val viewModel = taskEditor(repository)
            val due = InstantValue(Instant.parse("2026-08-10T16:30:00Z"))

            viewModel.open(9, snapshot(), 41, null)
            viewModel.onAction(TaskEditorAction.ChangeDue(due))
            viewModel.onAction(TaskEditorAction.SelectPriority(Priority.HIGH))
            viewModel.onAction(TaskEditorAction.SelectReminder(TaskReminderOption.CUSTOM))
            viewModel.onAction(TaskEditorAction.ChangeCustomReminderMinutes("120"))
            viewModel.onAction(TaskEditorAction.SelectRecurrenceKind(TaskRecurrenceKind.WEEKLY))
            viewModel.onAction(TaskEditorAction.ChangeRecurrenceInterval(3))
            viewModel.onAction(
                TaskEditorAction.ChangeRecurrenceTargetColumn(
                    viewModel.state.value.columnOptions
                        .single { it.name == "Doing" },
                ),
            )
            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()

            assertEquals("High", repository.savedDraft?.priority)
            assertEquals(120, repository.savedDraft?.reminderOffsetMinutes)
            assertEquals("Weekly", repository.savedDraft?.recurrenceKind)
            assertEquals(3, repository.savedDraft?.recurrenceInterval)
            assertEquals("Doing", repository.savedDraft?.recurrenceTargetColumn)
        }

    @Test
    fun `missing legacy column blocks save until a current column is selected`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val legacySnapshot =
                snapshot().copy(
                    tasks = snapshot().tasks.map { it.copy(category = "Removed column") },
                )
            val viewModel = taskEditor(repository)

            viewModel.open(9, legacySnapshot, 41, null)

            assertFalse(viewModel.state.value.categoryIsValid)
            assertFalse(viewModel.state.value.canSave)
            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()
            assertEquals(0, repository.saveAttempts)

            viewModel.onAction(
                TaskEditorAction.SelectCategory(
                    viewModel.state.value.columnOptions
                        .first(),
                ),
            )
            assertTrue(viewModel.state.value.canSave)
        }

    @Test
    fun `close requests share one dirty draft confirmation policy`() =
        runTest(dispatcher) {
            val viewModel = taskEditor(FakeBoardRepository())
            viewModel.open(9, snapshot(), null, "To Do")
            viewModel.onAction(TaskEditorAction.ChangeTitle("Unsaved"))

            viewModel.onAction(TaskEditorAction.RequestClose)
            assertTrue(viewModel.state.value.exitConfirmationVisible)
            assertFalse(viewModel.state.value.closeRequested)

            viewModel.onAction(TaskEditorAction.KeepEditing)
            assertFalse(viewModel.state.value.exitConfirmationVisible)

            viewModel.onAction(TaskEditorAction.RequestClose)
            viewModel.onAction(TaskEditorAction.DiscardAndClose)
            assertFalse(viewModel.state.value.exitConfirmationVisible)
            assertTrue(viewModel.state.value.closeRequested)
        }

    @Test
    fun `unfinished comment draft cannot be mistaken for a saveable task draft`() =
        runTest(dispatcher) {
            val viewModel = taskEditor(FakeBoardRepository())
            viewModel.open(9, snapshot(), 41, null)
            viewModel.onAction(TaskEditorAction.ChangeNewComment("Not submitted"))

            viewModel.onAction(TaskEditorAction.RequestClose)

            assertTrue(viewModel.state.value.exitConfirmationVisible)
            assertTrue(viewModel.state.value.hasUnsubmittedAuxiliaryDraft)
            assertFalse(viewModel.state.value.canSaveFromExitConfirmation)
        }

    @Test
    fun `process recreation preserves cleared schedule values and exit confirmation`() =
        runTest(dispatcher) {
            val due = InstantValue(Instant.parse("2026-08-12T16:30:00Z"))
            val savedState = SavedStateHandle()
            val originalSnapshot =
                snapshot().copy(
                    tasks =
                        snapshot().tasks.map {
                            it.copy(dueAt = due, recurrenceKind = "Weekly", recurrenceTargetColumn = "Doing")
                        },
                )
            val first = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            first.open(9, originalSnapshot, 41, null)
            first.onAction(TaskEditorAction.ChangeDue(null))
            first.onAction(TaskEditorAction.ChangeRecurrenceTargetColumn(null))
            first.onAction(TaskEditorAction.RequestClose)

            val restored = taskEditor(FakeBoardRepository(), savedStateHandle = savedState)
            restored.open(9, originalSnapshot, 41, null)

            assertNull(restored.state.value.dueAt)
            assertNull(restored.state.value.recurrenceTargetColumn)
            assertTrue(restored.state.value.exitConfirmationVisible)
            assertTrue(restored.state.value.isDirty)
        }

    @Test
    fun `board selection loads dependent columns and saves to returned destination identity`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val destination =
                BoardSnapshot(
                    board = Board(id = 4, workspaceId = 9, name = "Operations"),
                    columns = listOf(KanbanColumn(8, 4, "Queued", 0), KanbanColumn(9, 4, "Shipped", 1)),
                    tasks = emptyList(),
                    tags = emptyList(),
                )
            repository.availableBoards = listOf(snapshot().board, destination.board)
            repository.boardSnapshots[4] = destination
            val viewModel = taskEditor(repository)

            viewModel.open(9, snapshot(), 41, null)
            advanceUntilIdle()
            viewModel.onAction(TaskEditorAction.Catalog(TaskEditorCatalogAction.Open(TaskEditorCatalogSheet.BOARD)))
            advanceUntilIdle()
            assertEquals(
                listOf(3, 4),
                viewModel.state.value.catalogs.boards.items
                    .map { it.id }
                    .sorted(),
            )

            val boardWindow = viewModel.state.value.catalogs.boards
            viewModel.onAction(
                TaskEditorAction.Catalog(TaskEditorCatalogAction.Pick(4, boardWindow.readerGeneration, boardWindow.publication)),
            )
            assertFalse(viewModel.state.value.canSave)
            advanceUntilIdle()
            viewModel.onAction(TaskEditorAction.Catalog(TaskEditorCatalogAction.Open(TaskEditorCatalogSheet.CATEGORY)))
            advanceUntilIdle()
            assertEquals(
                listOf("Queued", "Shipped"),
                viewModel.state.value.catalogs.columns.items
                    .map { it.columnName },
            )

            val columnWindow = viewModel.state.value.catalogs.columns
            viewModel.onAction(TaskEditorAction.Catalog(TaskEditorCatalogAction.Pick(8, columnWindow.generation, columnWindow.publication)))
            advanceUntilIdle()
            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()

            assertEquals(4, repository.savedDraft?.boardId)
            assertEquals("Queued", repository.savedDraft?.category)
            assertEquals(
                4,
                viewModel.state.value.savedTaskIdentity
                    ?.boardId,
            )
            assertEquals(3, viewModel.state.value.originBoardId)
        }

    @Test
    fun `all day due confirmation clears work block and preserves UTC calendar date`() =
        runTest(dispatcher) {
            val repository = FakeBoardRepository()
            val timed = InstantValue(Instant.parse("2026-11-01T16:30:00Z"))
            val workStart = InstantValue(Instant.parse("2026-11-01T14:00:00Z"))
            val workEnd = InstantValue(Instant.parse("2026-11-01T15:00:00Z"))
            val source =
                snapshot().copy(
                    tasks = snapshot().tasks.map { it.copy(dueAt = timed, startAt = workStart, endAt = workEnd) },
                )
            val viewModel = taskEditor(repository)

            viewModel.open(9, source, 41, null)
            viewModel.onAction(TaskEditorAction.ChangeDueAllDay(true))
            assertTrue(viewModel.state.value.allDayWorkBlockConfirmationVisible)
            assertEquals(workStart, viewModel.state.value.startAt)

            viewModel.onAction(TaskEditorAction.ConfirmDueAllDay)
            viewModel.onAction(TaskEditorAction.ChangeAllDayDueDate(LocalDate.of(2026, 11, 1)))
            assertEquals(
                "2026-11-01T00:00:00Z",
                viewModel.state.value.dueAt
                    .toString(),
            )
            assertNull(viewModel.state.value.startAt)
            assertNull(viewModel.state.value.endAt)

            viewModel.onAction(TaskEditorAction.Save)
            advanceUntilIdle()
            assertEquals("2026-11-01T00:00:00Z", repository.savedDraft?.dueAt.toString())
            assertNull(repository.savedDraft?.startAt)
            assertNull(repository.savedDraft?.endAt)
        }

    @Test
    fun `checklist title edit and each neighbor move are acknowledged before Done`() =
        runTest(dispatcher) {
            val savedState = SavedStateHandle()
            val repository = FakeBoardRepository()
            val checklistRepository = FakeTaskChecklistOrderRepository()
            val source = checklistSnapshot()
            val first = taskEditor(repository, savedStateHandle = savedState, checklistOrderRepository = checklistRepository)

            first.open(9, source, 41, null)
            val firstStep = requireNotNull(first.state.value.task).steps.first()
            val editWindow = first.state.value.checklistCatalog
            first.onAction(TaskEditorAction.BeginStepEdit(firstStep, editWindow.identity, editWindow.publication))
            first.onAction(TaskEditorAction.ChangeStepEditTitle("Updated first"))
            first.onAction(TaskEditorAction.SaveStepEdit)
            advanceUntilIdle()
            assertEquals("Updated first", repository.savedStep?.title)

            first.onAction(TaskEditorAction.ShowChecklistOrder)
            val moveWindow = first.state.value.checklistCatalog
            first.onAction(TaskEditorAction.MoveChecklistStep(firstStep.id, 1, moveWindow.identity, moveWindow.publication))
            advanceUntilIdle()
            assertEquals(
                com.johnsontech.kanbantasker.core.model
                    .TaskStepPositionCommand(9, 41, firstStep.id, 1, "revision-1"),
                checklistRepository.positionRequest,
            )
            assertNull(checklistRepository.request)

            val restored =
                taskEditor(
                    repository,
                    savedStateHandle = savedState,
                    checklistOrderRepository = checklistRepository,
                )
            restored.open(9, source, 41, null)
            assertEquals(listOf(12, 11), restored.state.value.checklistOrder.draftIds)
            assertNull(checklistRepository.request)

            restored.onAction(TaskEditorAction.SaveChecklistOrder)
            advanceUntilIdle()
            assertNull(checklistRepository.request)
            assertFalse(restored.state.value.checklistOrder.visible)
        }

    private fun taskEditor(
        repository: FakeBoardRepository,
        attachmentTransfers: FakeAttachmentTransferRepository = FakeAttachmentTransferRepository(),
        savedStateHandle: SavedStateHandle = SavedStateHandle(),
        checklistOrderRepository: FakeTaskChecklistOrderRepository = FakeTaskChecklistOrderRepository(),
        taskMutationSignals: FakeTaskMutationSignals = FakeTaskMutationSignals(),
    ) = TaskEditorViewModel(
        TaskEditorDependencies(
            repository,
            attachmentTransfers,
            FakeSessionRepository(),
            taskEditorListReads(repository.collectionOwner),
            checklistOrderRepository,
            taskMutationSignals,
            TaskEditorCatalogDependencies(
                TaskEditorCatalogFixtures(repository.collectionOwner, { board ->
                    repository.boardSnapshots.getValue(board).let {
                        TaskEditorContext(it.board, it.columns, it.tags)
                    }
                }, { repository.availableBoards }).boards,
                TaskEditorCatalogFixtures(repository.collectionOwner, { board ->
                    repository.boardSnapshots.getValue(board).let {
                        TaskEditorContext(it.board, it.columns, it.tags)
                    }
                }, { repository.availableBoards }).columns,
                TaskEditorCatalogFixtures(repository.collectionOwner, { board ->
                    repository.boardSnapshots.getValue(board).let {
                        TaskEditorContext(it.board, it.columns, it.tags)
                    }
                }, { repository.availableBoards }).tags,
                io.mockk.mockk(),
            ),
            checklistOrderRepository.asChecklist(repository),
            taskActivityFixture(repository),
        ),
        repository,
        savedStateHandle,
    ).also { repositories[it] = repository }

    private fun TaskEditorViewModel.open(
        workspaceId: Int,
        snapshot: BoardSnapshot,
        taskId: Int?,
        initialCategory: String?,
    ) {
        repositories.getValue(this).boardSnapshots[snapshot.board.id] = snapshot
        open(TaskEditorOpenRequest(workspaceId, snapshot.board.id, taskId, initialCategory))
        dispatcher.scheduler.runCurrent()
    }

    private fun snapshot(activity: TaskActivityEntry? = null): BoardSnapshot =
        BoardSnapshot(
            board = Board(id = 3, workspaceId = 9, name = "Delivery"),
            columns =
                listOf(
                    KanbanColumn(1, 3, "To Do", 0),
                    KanbanColumn(2, 3, "Doing", 1),
                ),
            tasks =
                listOf(
                    KanbanTask(
                        id = 41,
                        boardId = 3,
                        title = "Original",
                        category = "To Do",
                        activityEntries = listOfNotNull(activity),
                    ),
                ),
            tags = emptyList(),
        )

    private fun checklistSnapshot(): BoardSnapshot =
        snapshot().copy(
            tasks =
                snapshot().tasks.map { task ->
                    task.copy(
                        steps =
                            listOf(
                                TaskStep(11, task.id, "First", false, 0),
                                TaskStep(12, task.id, "Second", false, 1),
                            ),
                    )
                },
        )
}

private class FakeBoardRepository(
    private val createdTaskId: Int = 73,
) : BoardRepository,
    TaskEditorRepository {
    override val collectionOwner = MutableStateFlow<CollectionOwner?>(CollectionOwner("test", 17, 0, 0))

    override suspend fun context(
        workspaceId: Int,
        boardId: Int,
        expectedOwner: CollectionOwner,
    ): Outcome<TaskEditorContext> {
        val source = requireNotNull(boardSnapshots[boardId])
        return Outcome.Success(TaskEditorContext(source.board, source.columns, source.tags))
    }

    override suspend fun load(
        workspaceId: Int,
        boardId: Int,
        taskId: Int?,
        expectedOwner: CollectionOwner,
    ): Outcome<TaskEditorContent> {
        val source = requireNotNull(boardSnapshots[boardId])
        val task = taskId?.let { source.tasks.first { it.id == taskId } }
        return Outcome.Success(TaskEditorContent(TaskEditorContext(source.board, source.columns, source.tags), task))
    }

    private val snapshot = MutableStateFlow<BoardSnapshot?>(null)
    var savedDraft: TaskDraft? = null
    var savedStep: TaskStep? = null
    var moveRequest: MoveTaskRequest? = null
    var copyRequest: Triple<Int, Int, Int>? = null
    var deletedTaskId: Int? = null
    var saveFailure: AppError? = null
    var saveAttempts: Int = 0
    var availableBoards: List<Board> = emptyList()
    val boardSnapshots = mutableMapOf<Int, BoardSnapshot>()

    override fun boards(workspaceId: Int): Flow<List<Board>> = MutableStateFlow(emptyList())

    override fun snapshot(
        workspaceId: Int,
        boardId: Int,
    ): Flow<BoardSnapshot?> = snapshot

    override suspend fun refresh(workspaceId: Int): Outcome<List<Board>> = Outcome.Success(availableBoards)

    override suspend fun refreshBoard(
        workspaceId: Int,
        boardId: Int,
    ): Outcome<BoardSnapshot> = Outcome.Success(requireNotNull(boardSnapshots[boardId]))

    override suspend fun task(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<KanbanTask> = error("Not used")

    override suspend fun createBoard(
        workspaceId: Int,
        name: String,
        description: String?,
    ): Outcome<Board> = error("Not used")

    override suspend fun updateBoard(
        workspaceId: Int,
        board: Board,
    ): Outcome<Board> = error("Not used")

    override suspend fun archiveBoard(
        workspaceId: Int,
        boardId: Int,
    ): Outcome<Unit> = error("Not used")

    override suspend fun saveOwnedTask(
        workspaceId: Int,
        draft: TaskDraft,
        expectedOwner: com.johnsontech.kanbantasker.core.model.CollectionOwner,
        isAdmitted: () -> Boolean,
    ): Outcome<KanbanTask> = if (isAdmitted()) saveTask(workspaceId, draft) else Outcome.Failure(AppError.Access("Owner retired"))

    override suspend fun saveTask(
        workspaceId: Int,
        draft: TaskDraft,
    ): Outcome<KanbanTask> {
        saveAttempts += 1
        savedDraft = draft
        saveFailure?.let { return Outcome.Failure(it) }
        return Outcome.Success(
            KanbanTask(
                id = if (draft.id == 0) createdTaskId else draft.id,
                boardId = draft.boardId,
                title = draft.title,
                description = draft.description,
                category = draft.category,
                dueAt = draft.dueAt,
            ),
        )
    }

    override suspend fun moveTask(
        workspaceId: Int,
        taskId: Int,
        request: MoveTaskRequest,
    ): Outcome<MoveTaskResult> {
        moveRequest = request
        val task = KanbanTask(taskId, 3, "Original", category = request.category)
        return Outcome.Success(MoveTaskResult(task, emptyList(), request.clientMoveId))
    }

    override suspend fun archiveTask(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<Unit> = error("Not used")

    override suspend fun deleteTask(
        workspaceId: Int,
        taskId: Int,
    ): Outcome<Unit> {
        deletedTaskId = taskId
        return Outcome.Success(Unit)
    }

    override suspend fun copyTaskToList(
        workspaceId: Int,
        listId: Int,
        taskId: Int,
    ): Outcome<TaskListItem> {
        copyRequest = Triple(workspaceId, listId, taskId)
        return Outcome.Success(TaskListItem(id = 88, listId = listId, title = "Original", listName = "Inbox"))
    }

    override suspend fun saveStep(
        workspaceId: Int,
        taskId: Int,
        step: TaskStep,
    ): Outcome<TaskStep> {
        savedStep = step
        return Outcome.Success(step.copy(id = 73))
    }

    override suspend fun deleteStep(
        workspaceId: Int,
        taskId: Int,
        stepId: Int,
    ): Outcome<Unit> = Outcome.Success(Unit)

    override suspend fun addActivity(
        workspaceId: Int,
        taskId: Int,
        body: String,
    ): Outcome<TaskActivityEntry> =
        Outcome.Success(
            TaskActivityEntry(1, taskId, authorDisplayName = "Tester", body = body, createdAt = InstantValue(Instant.EPOCH)),
        )

    override suspend fun updateActivity(
        workspaceId: Int,
        taskId: Int,
        activityId: Int,
        body: String,
    ): Outcome<TaskActivityEntry> =
        Outcome.Success(
            TaskActivityEntry(
                id = activityId,
                taskId = taskId,
                authorUserProfileId = 1,
                authorDisplayName = "Tester",
                body = body,
                createdAt = InstantValue(Instant.EPOCH),
            ),
        )

    override suspend fun deleteActivity(
        workspaceId: Int,
        taskId: Int,
        activityId: Int,
    ): Outcome<Unit> = Outcome.Success(Unit)

    override suspend fun attachmentPage(
        owner: CollectionOwner,
        query: TaskAttachmentPageQuery,
    ): Outcome<TaskAttachmentPage> =
        Outcome.Success(
            TaskAttachmentPage(
                CollectionPage(emptyList(), null, "attachments", 0),
                isAnchoredWindow = false,
            ),
        )
}

private fun taskActivityFixture(board: FakeBoardRepository): com.johnsontech.kanbantasker.core.domain.TaskActivityRepository {
    val reader = io.mockk.mockk<com.johnsontech.kanbantasker.core.domain.TaskActivityRepository>()
    val changed = mutableMapOf<Int, TaskActivityEntry>()
    val removed = mutableSetOf<Int>()
    var revision = 1

    fun rows(taskId: Int): List<TaskActivityEntry> =
        (
            board.boardSnapshots.values
                .flatMap { it.tasks }
                .firstOrNull { it.id == taskId }
                ?.activityEntries
                .orEmpty()
                .filterNot { it.id in changed || it.id in removed } + changed.values.filter { it.taskId == taskId }
        ).sortedWith(compareByDescending<TaskActivityEntry> { it.createdAt.value }.thenByDescending(TaskActivityEntry::id))
    io.mockk.coEvery { reader.page(any(), any()) } answers {
        val query = secondArg<com.johnsontech.kanbantasker.core.model.TaskActivityPageQuery>()
        val values = rows(query.taskId)
        Outcome.Success(
            com.johnsontech.kanbantasker.core.model
                .TaskActivityPage(CollectionPage(values, null, "revision-$revision", values.size), false),
        )
    }
    io.mockk.coEvery { reader.add(any(), any()) } coAnswers {
        val command = secondArg<com.johnsontech.kanbantasker.core.model.TaskActivityCreateCommand>()
        board.addActivity(command.workspaceId, command.taskId, command.body).also {
            if (it is Outcome.Success) changed[it.value.id] = it.value
            revision += 1
        }
    }
    io.mockk.coEvery { reader.update(any(), any()) } coAnswers {
        val command = secondArg<com.johnsontech.kanbantasker.core.model.TaskActivityUpdateCommand>()
        board.updateActivity(command.workspaceId, command.taskId, command.activityId, command.body).also {
            if (it is Outcome.Success) changed[it.value.id] = it.value
            revision += 1
        }
    }
    io.mockk.coEvery { reader.delete(any(), any()) } coAnswers {
        val command = secondArg<com.johnsontech.kanbantasker.core.model.TaskActivityDeleteCommand>()
        removed += command.activityId
        changed.remove(command.activityId)
        revision += 1
        board.deleteActivity(command.workspaceId, command.taskId, command.activityId)
    }
    return reader
}

private class FakeTaskChecklistOrderRepository : TaskChecklistOrderRepository {
    var positionRequest: com.johnsontech.kanbantasker.core.model.TaskStepPositionCommand? = null
    private var positions: Map<Int, Int> = emptyMap()
    private var revision = 1

    fun asChecklist(board: FakeBoardRepository): com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository {
        val checklist = io.mockk.mockk<com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository>()

        fun rows(taskId: Int): List<TaskStep> {
            val original =
                board.boardSnapshots.values
                    .flatMap { it.tasks }
                    .firstOrNull { it.id == taskId }
                    ?.steps
                    .orEmpty()
            val saved = board.savedStep?.takeIf { it.taskId == taskId }
            return (original.filterNot { it.id == saved?.id } + listOfNotNull(saved))
                .map { it.copy(position = positions[it.id] ?: it.position) }
                .sortedWith(compareBy(TaskStep::position, TaskStep::id))
        }
        io.mockk.coEvery { checklist.page(any(), any()) } answers {
            val query = secondArg<com.johnsontech.kanbantasker.core.model.TaskChecklistPageQuery>()
            val values = rows(query.taskId)
            Outcome.Success(
                com.johnsontech.kanbantasker.core.model.TaskChecklistPage(
                    com.johnsontech.kanbantasker.core.model
                        .CollectionPage(values, null, "revision-$revision", values.size),
                    values.count(TaskStep::isComplete),
                    false,
                ),
            )
        }
        io.mockk.coEvery { checklist.append(any(), any()) } coAnswers {
            val command = secondArg<com.johnsontech.kanbantasker.core.model.TaskStepAppendCommand>()
            val saved = board.saveStep(command.workspaceId, command.taskId, TaskStep(0, command.taskId, command.title, false, 0))
            val step = (saved as Outcome.Success).value
            revision += 1
            Outcome.Success(
                com.johnsontech.kanbantasker.core.model
                    .TaskStepReceipt(step, "revision-$revision"),
            )
        }
        io.mockk.coEvery { checklist.position(any(), any()) } answers {
            val command = secondArg<com.johnsontech.kanbantasker.core.model.TaskStepPositionCommand>()
            positionRequest = command
            val values = rows(command.taskId).toMutableList()
            val from = values.indexOfFirst { it.id == command.stepId }
            java.util.Collections.swap(values, from, from + command.direction)
            positions = values.mapIndexed { index, step -> step.id to index }.toMap()
            revision += 1
            Outcome.Success(
                com.johnsontech.kanbantasker.core.model
                    .TaskStepReceipt(values.first { it.id == command.stepId }, "revision-$revision"),
            )
        }
        io.mockk.coEvery { checklist.step(any(), any()) } answers {
            val query = secondArg<com.johnsontech.kanbantasker.core.model.TaskStepReadQuery>()
            Outcome.Success(rows(query.taskId).first { it.id == query.stepId })
        }
        io.mockk.coEvery { checklist.rename(any(), any()) } coAnswers {
            val command = secondArg<com.johnsontech.kanbantasker.core.model.TaskStepTitleCommand>()
            val current = rows(command.taskId).first { it.id == command.stepId }
            board.saveStep(command.workspaceId, command.taskId, current.copy(title = command.title))
        }
        io.mockk.coEvery { checklist.setCompletion(any(), any()) } coAnswers {
            val command = secondArg<com.johnsontech.kanbantasker.core.model.TaskStepCompletionCommand>()
            val current = rows(command.taskId).first { it.id == command.stepId }
            board.saveStep(command.workspaceId, command.taskId, current.copy(isComplete = command.isComplete))
        }
        io.mockk.coEvery { checklist.delete(any(), any()) } coAnswers {
            val query = secondArg<com.johnsontech.kanbantasker.core.model.TaskStepReadQuery>()
            board.deleteStep(query.workspaceId, query.taskId, query.stepId)
        }
        return checklist
    }

    var request: Triple<Int, Int, List<Int>>? = null
    var result: Outcome<Unit> = Outcome.Success(Unit)

    override suspend fun reorderSteps(
        workspaceId: Int,
        taskId: Int,
        orderedStepIds: List<Int>,
    ): Outcome<Unit> {
        request = Triple(workspaceId, taskId, orderedStepIds)
        return result
    }
}

private class FakeTaskMutationSignals : TaskMutationSignals {
    override val events: Flow<TaskMutationSignal> = emptyFlow()
    val published = mutableListOf<TaskMutationSignal>()

    override suspend fun publish(signal: TaskMutationSignal) {
        published += signal
    }
}

private class FakeSessionRepository : SessionRepository {
    private val mutableState =
        MutableStateFlow<SessionState>(
            SessionState.Authenticated(AuthUser(1, "Tester", "tester@example.com")),
        )
    override val state: StateFlow<SessionState> = mutableState

    override suspend fun restore(expectedGeneration: Long) = Unit

    override suspend fun exchangeMicrosoftToken(
        providerAccessToken: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun googleLoginChallenge() = error("Not used")

    override suspend fun exchangeGoogleCredential(
        challengeHandle: String,
        idToken: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun exchangeBrowserCode(
        code: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun refresh(expectedGeneration: Long): Outcome<AuthUser> = error("Not used")

    override suspend fun replaceSession(session: com.johnsontech.kanbantasker.core.model.AuthSession): Outcome<AuthUser> = error("Not used")

    override suspend fun logout(expectedGeneration: Long) = Unit

    override fun currentAccessToken(): String? = null
}

private class FakeAttachmentTransferRepository : AttachmentTransferRepository {
    override val transfers: StateFlow<List<AttachmentTransfer>> = MutableStateFlow(emptyList())
    var stageResult: Outcome<String> = Outcome.Success("upload-1")
    var stageAttempts: Int = 0

    override suspend fun stageAndSchedule(
        workspaceId: Int,
        taskId: Int,
        source: LocalContentSelection,
    ): Outcome<String> {
        stageAttempts += 1
        return stageResult
    }

    override suspend fun retry(clientUploadId: String): Outcome<Unit> = error("Not used")

    override suspend fun cancel(clientUploadId: String): Outcome<Unit> = error("Not used")

    override suspend fun delete(
        workspaceId: Int,
        taskId: Int,
        attachmentId: Int,
    ): Outcome<Unit> = error("Not used")

    override suspend fun download(
        workspaceId: Int,
        taskId: Int,
        attachmentId: Int,
    ): Outcome<DownloadedAttachment> = error("Not used")
}
