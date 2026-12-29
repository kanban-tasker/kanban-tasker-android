package com.johnsontech.kanbantasker.feature.integrations

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.domain.MicrosoftTodoRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoStatus
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import com.johnsontech.kanbantasker.core.model.Priority
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.Workspace
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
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
class MicrosoftTodoViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val todoRepository = mockk<MicrosoftTodoRepository>()
    private val boardRepository = mockk<BoardRepository>()
    private val workspaceRepository = mockk<WorkspaceRepository>()
    private val sessionRepository = mockk<SessionRepository>()
    private val selectedWorkspaceId = MutableStateFlow<Int?>(WORKSPACE_ID)
    private val workspaces =
        MutableStateFlow(
            listOf(
                Workspace(WORKSPACE_ID, "Primary"),
                Workspace(SECOND_WORKSPACE_ID, "Other"),
            ),
        )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        every { workspaceRepository.selectedWorkspaceId } returns selectedWorkspaceId
        every { workspaceRepository.workspaces } returns workspaces
        every { sessionRepository.state } returns
            MutableStateFlow(SessionState.Authenticated(AuthUser(1, "Person", "person@example.com")))
        coEvery { todoRepository.refreshStatus() } returns Outcome.Success(connectedStatus())
        coEvery { todoRepository.refresh() } returns
            Outcome.Success(
                MicrosoftTodoSnapshot("account", emptyList(), emptyList()),
            )
        coEvery { boardRepository.refresh(WORKSPACE_ID) } returns
            Outcome.Success(
                listOf(
                    Board(id = SECOND_BOARD_ID, name = "Zeta"),
                    Board(id = BOARD_ID, name = "Alpha"),
                    Board(id = 99, name = "Archived", archivedAt = InstantValue(Instant.EPOCH)),
                ),
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `authoritative active boards load only after import is requested`() =
        runTest(dispatcher) {
            val viewModel = viewModel()

            advanceUntilIdle()

            assertTrue(
                viewModel.state.value.importDestination.boards
                    .isEmpty(),
            )
            viewModel.requestSingleImport("list-1", "task-1")
            advanceUntilIdle()

            val destination = viewModel.state.value.importDestination
            assertEquals(listOf("Alpha", "Zeta"), destination.boards.map(Board::name))
            assertNull(destination.selectedBoardId)
            assertNull(destination.selectedColumnName)
            assertFalse(destination.canImport)
        }

    @Test
    fun `single import is disabled until an authoritative column is selected`() =
        runTest(dispatcher) {
            configureBoardSnapshot()
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.requestSingleImport("list-1", "task-1")
            advanceUntilIdle()

            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectBoard(BOARD_ID))
            advanceUntilIdle()

            assertEquals(
                listOf("Ready", "Done"),
                viewModel.state.value.importDestination.columns
                    .map(KanbanColumn::columnName),
            )
            assertFalse(viewModel.state.value.importDestination.canImport)

            viewModel.confirmImport()
            advanceUntilIdle()

            coVerify(exactly = 0) { todoRepository.importOne(any(), any(), any()) }
            assertEquals(
                "Select an active board and column before importing.",
                viewModel.state.value.importDestination.error
                    ?.message,
            )
        }

    @Test
    fun `single and bulk imports use the explicitly selected board column and priority`() =
        runTest(dispatcher) {
            configureBoardSnapshot()
            val expectedOptions =
                MicrosoftTodoImportOptions(
                    workspaceId = WORKSPACE_ID,
                    boardId = BOARD_ID,
                    columnName = "Ready",
                    priority = Priority.HIGH.wireValue,
                    mapImportantToHigh = false,
                    preserveDates = false,
                )
            coEvery { todoRepository.importOne("list-1", "task-1", expectedOptions) } returns
                Outcome.Success(
                    KanbanTask(id = 501, boardId = BOARD_ID, title = "Imported", category = "Ready"),
                )
            coEvery { todoRepository.import(any(), expectedOptions) } returns Outcome.Success(2)
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.requestSingleImport("list-1", "task-1")
            advanceUntilIdle()

            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectBoard(BOARD_ID))
            advanceUntilIdle()
            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectColumn("Ready"))
            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectPriority(Priority.HIGH))
            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SetMapImportantToHigh(false))
            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SetPreserveDates(false))
            advanceUntilIdle()

            assertTrue(viewModel.state.value.importDestination.canImport)
            viewModel.confirmImport()
            advanceUntilIdle()
            coVerify(exactly = 1) { todoRepository.importOne("list-1", "task-1", expectedOptions) }

            viewModel.toggleSelection("list-1", "task-1")
            viewModel.toggleSelection("list-2", "task-2")
            viewModel.requestSelectedImport()
            advanceUntilIdle()
            viewModel.confirmImport()
            advanceUntilIdle()

            coVerify(exactly = 1) {
                todoRepository.import(
                    match { it.toSet() == setOf("list-1" to "task-1", "list-2" to "task-2") },
                    expectedOptions,
                )
            }
            assertTrue(
                viewModel.state.value.selected
                    .isEmpty(),
            )
        }

    @Test
    fun `import workspace change clears dependent fields without changing global workspace`() =
        runTest(dispatcher) {
            configureBoardSnapshot()
            coEvery { boardRepository.refresh(SECOND_WORKSPACE_ID) } returns
                Outcome.Success(
                    listOf(Board(id = 80, name = "Other account board")),
                )
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.requestSingleImport("list-1", "task-1")
            advanceUntilIdle()
            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectBoard(BOARD_ID))
            advanceUntilIdle()
            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectColumn("Ready"))

            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectWorkspace(SECOND_WORKSPACE_ID))
            advanceUntilIdle()

            val destination = viewModel.state.value.importDestination
            assertEquals(SECOND_WORKSPACE_ID, destination.workspaceId)
            assertEquals(listOf(80), destination.boards.map(Board::id))
            assertNull(destination.selectedBoardId)
            assertNull(destination.selectedColumnName)
            assertFalse(destination.canImport)
            assertEquals(WORKSPACE_ID, selectedWorkspaceId.value)
        }

    @Test
    fun `feature denial remains typed while connected status stays visible and can be dismissed`() =
        runTest(dispatcher) {
            val denial =
                AppError.FeatureDenied(
                    message = "Microsoft To Do is not included in this plan.",
                    feature = "microsoft_todo",
                    billingState = "limited",
                )
            coEvery { todoRepository.refresh() } returns Outcome.Failure(denial)

            val viewModel = viewModel()
            advanceUntilIdle()

            assertTrue(
                viewModel.state.value.status
                    ?.isConnected == true,
            )
            assertEquals(denial, viewModel.state.value.error)

            viewModel.dismissError()

            assertTrue(
                viewModel.state.value.status
                    ?.isConnected == true,
            )
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `failed bulk import keeps selection and retry reuses the selected destination`() =
        runTest(dispatcher) {
            configureBoardSnapshot()
            val denial =
                AppError.FeatureDenied(
                    message = "Import limit reached.",
                    feature = "microsoft_todo",
                    billingState = "required",
                )
            coEvery { todoRepository.import(any(), any()) } returns Outcome.Failure(denial) andThen Outcome.Success(1)
            val viewModel = viewModel()
            advanceUntilIdle()
            viewModel.requestSelectedImport()
            viewModel.toggleSelection("list-1", "task-1")
            viewModel.requestSelectedImport()
            advanceUntilIdle()
            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectBoard(BOARD_ID))
            advanceUntilIdle()
            viewModel.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectColumn("Ready"))
            viewModel.confirmImport()
            advanceUntilIdle()

            assertEquals(setOf(MicrosoftTodoTaskKey("list-1", "task-1")), viewModel.state.value.selected)
            assertEquals(denial, viewModel.state.value.error)
            assertFalse(viewModel.state.value.bulkImporting)

            viewModel.retry()
            advanceUntilIdle()

            coVerify(exactly = 2) {
                todoRepository.import(
                    listOf("list-1" to "task-1"),
                    match { it.workspaceId == WORKSPACE_ID && it.boardId == BOARD_ID && it.columnName == "Ready" },
                )
            }
            assertTrue(
                viewModel.state.value.selected
                    .isEmpty(),
            )
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `selection is retained when filters temporarily hide a task`() =
        runTest(dispatcher) {
            coEvery { todoRepository.refresh() } returns
                Outcome.Success(
                    MicrosoftTodoSnapshot(
                        accountName = "account",
                        lists = emptyList(),
                        tasks = listOf(todoTask("first", "Visible"), todoTask("second", "Hidden")),
                    ),
                )
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.toggleSelection("list", "second")
            viewModel.updateSearch("Visible")

            assertEquals(
                listOf("first"),
                viewModel.state.value.visibleTasks
                    .map { it.externalTaskId },
            )
            assertEquals(setOf(MicrosoftTodoTaskKey("list", "second")), viewModel.state.value.selected)
        }

    @Test
    fun `failed optimistic completion rolls back only its task`() =
        runTest(dispatcher) {
            val task = todoTask("first", "Task")
            coEvery { todoRepository.refresh() } returns
                Outcome.Success(MicrosoftTodoSnapshot("account", emptyList(), listOf(task)))
            coEvery { todoRepository.setCompletion("list", "first", true) } returns
                Outcome.Failure(AppError.Network("Completion failed"))
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.setCompletion("list", "first", true)
            advanceUntilIdle()

            assertTrue(
                viewModel.state.value.completionOverrides
                    .isEmpty(),
            )
            assertTrue(
                viewModel.state.value.completionGrace
                    .isEmpty(),
            )
            assertEquals(AppError.Network("Completion failed"), viewModel.state.value.error)
            assertEquals(
                "notStarted",
                viewModel.state.value.visibleTasks
                    .single()
                    .status,
            )
        }

    @Test
    fun `completed task hides after brief optimistic feedback without waiting for provider`() =
        runTest(dispatcher) {
            val task = todoTask("first", "Task")
            val completion = CompletableDeferred<Outcome<MicrosoftTodoTask>>()
            coEvery { todoRepository.refresh() } returns
                Outcome.Success(MicrosoftTodoSnapshot("account", emptyList(), listOf(task)))
            coEvery { todoRepository.setCompletion("list", "first", true) } coAnswers { completion.await() }
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.setCompletion("list", "first", true)
            runCurrent()

            assertTrue(
                viewModel.state.value.visibleTasks
                    .single()
                    .status == "notStarted",
            )
            assertEquals(true, viewModel.state.value.completionOverrides[MicrosoftTodoTaskKey("list", "first")])

            advanceTimeBy(250)
            runCurrent()

            assertTrue(
                viewModel.state.value.visibleTasks
                    .isEmpty(),
            )
            coEvery { todoRepository.refresh() } returns
                Outcome.Success(
                    MicrosoftTodoSnapshot("account", emptyList(), listOf(task.copy(status = "completed"))),
                )
            completion.complete(Outcome.Success(task.copy(status = "completed")))
            advanceUntilIdle()

            assertTrue(
                viewModel.state.value.visibleTasks
                    .isEmpty(),
            )
            assertTrue(
                viewModel.state.value.completionOverrides
                    .isEmpty(),
            )
        }

    @Test
    fun `provider failure restores a task hidden by optimistic completion`() =
        runTest(dispatcher) {
            val task = todoTask("first", "Task")
            val completion = CompletableDeferred<Outcome<MicrosoftTodoTask>>()
            coEvery { todoRepository.refresh() } returns
                Outcome.Success(MicrosoftTodoSnapshot("account", emptyList(), listOf(task)))
            coEvery { todoRepository.setCompletion("list", "first", true) } coAnswers { completion.await() }
            val viewModel = viewModel()
            advanceUntilIdle()

            viewModel.setCompletion("list", "first", true)
            runCurrent()
            advanceTimeBy(250)
            runCurrent()
            assertTrue(
                viewModel.state.value.visibleTasks
                    .isEmpty(),
            )

            completion.complete(Outcome.Failure(AppError.Network("Completion failed")))
            advanceUntilIdle()

            assertEquals(
                "first",
                viewModel.state.value.visibleTasks
                    .single()
                    .externalTaskId,
            )
            assertEquals(AppError.Network("Completion failed"), viewModel.state.value.error)
        }

    private fun configureBoardSnapshot() {
        coEvery { boardRepository.refreshBoard(WORKSPACE_ID, BOARD_ID) } returns
            Outcome.Success(
                BoardSnapshot(
                    board = Board(id = BOARD_ID, name = "Alpha"),
                    columns =
                        listOf(
                            KanbanColumn(id = 3, boardId = BOARD_ID, columnName = "Archive", position = 3, isArchive = true),
                            KanbanColumn(id = 2, boardId = BOARD_ID, columnName = "Done", position = 2),
                            KanbanColumn(id = 1, boardId = BOARD_ID, columnName = "Ready", position = 1),
                        ),
                    tasks = emptyList(),
                    tags = emptyList(),
                ),
            )
    }

    @Test
    fun `paged column import composition never hydrates all tasks and stops removed destinations`() =
        runTest(dispatcher) {
            val columns = mockk<ColumnCatalogRepository>()
            val selectedColumn = KanbanColumn(80, BOARD_ID, "Remote", 80)
            every { columns.collectionOwner } returns MutableStateFlow(CollectionOwner("development", 1, 1, 1))
            coEvery { columns.page(WORKSPACE_ID, BOARD_ID, "", null, expectedOwner = any()) } returns
                Outcome.Success(CollectionPage(listOf(selectedColumn), null, "v1", 1))
            coEvery { columns.detail(WORKSPACE_ID, BOARD_ID, 80, expectedOwner = any()) } returns Outcome.Success(selectedColumn)
            val model = viewModel(columns)
            runCurrent()
            model.requestSingleImport("list", "task")
            runCurrent()
            model.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectBoard(BOARD_ID))
            runCurrent()
            coVerify(exactly = 0) { boardRepository.refreshBoard(any(), any()) }
            model.onImportDestinationAction(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Open))
            runCurrent()
            model.onImportDestinationAction(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Select(80)))
            runCurrent()
            assertTrue(model.state.value.importDestination.canImport)
            coEvery { columns.detail(WORKSPACE_ID, BOARD_ID, 80, expectedOwner = any()) } returns Outcome.Failure(AppError.NotFound())
            model.confirmImport()
            runCurrent()
            coVerify(exactly = 0) { todoRepository.importOne(any(), any(), any()) }
            assertFalse(model.state.value.validatingImport)
            assertFalse(model.state.value.importDestination.canImport)
            model.retryImportDestination()
            runCurrent()
            assertTrue(model.state.value.importDestination.columnPickerVisible)
            coVerify(exactly = 0) { todoRepository.importOne(any(), any(), any()) }
        }

    @Test
    fun `modern destination composition avoids complete catalogs and reauthorizes board before import`() =
        runTest(dispatcher) {
            val columns = mockk<ColumnCatalogRepository>()
            val workspaces = mockk<WorkspaceCatalogRepository>()
            val boards = mockk<BoardCatalogRepository>()
            val owner = MutableStateFlow(CollectionOwner("development", 1, 1, 1))
            every { columns.collectionOwner } returns owner
            every { workspaces.collectionOwner } returns owner
            every { boards.collectionOwner } returns owner
            coEvery { workspaces.metadata(WORKSPACE_ID, expectedOwner = any()) } returns
                Outcome.Success(Workspace(WORKSPACE_ID, "Exact workspace"))
            coEvery { boards.metadata(WORKSPACE_ID, BOARD_ID, expectedOwner = any()) } returns
                Outcome.Success(Board(BOARD_ID, WORKSPACE_ID, name = "Exact board"))
            val column = KanbanColumn(80, BOARD_ID, "Exact column", 1)
            coEvery { columns.page(WORKSPACE_ID, BOARD_ID, "", null, expectedOwner = any()) } returns
                Outcome.Success(CollectionPage(listOf(column), null, "v1", 1))
            coEvery { columns.detail(WORKSPACE_ID, BOARD_ID, 80, expectedOwner = any()) } returns Outcome.Success(column)
            val model = viewModel(columns, workspaces, boards)
            runCurrent()
            model.requestSingleImport("list", "task")
            runCurrent()
            model.onImportDestinationAction(MicrosoftTodoImportDestinationAction.SelectBoard(BOARD_ID))
            runCurrent()
            model.onImportDestinationAction(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Open))
            runCurrent()
            model.onImportDestinationAction(MicrosoftTodoImportDestinationAction.Columns(MicrosoftTodoColumnAction.Select(80)))
            runCurrent()
            assertTrue(model.state.value.importDestination.canImport)
            coEvery { boards.metadata(WORKSPACE_ID, BOARD_ID, expectedOwner = any()) } returns Outcome.Failure(AppError.NotFound())
            model.confirmImport()
            runCurrent()
            assertFalse(model.state.value.importDestination.canImport)
            assertFalse(model.state.value.validatingImport)
            coVerify(exactly = 0) { boardRepository.refresh(any()) }
            coVerify(exactly = 0) { boardRepository.refreshBoard(any(), any()) }
            coVerify(exactly = 0) { todoRepository.importOne(any(), any(), any()) }
            coVerify(exactly = 0) { workspaceRepository.select(any()) }
        }

    private fun viewModel(
        columns: ColumnCatalogRepository? = null,
        workspaces: WorkspaceCatalogRepository? = null,
        boards: BoardCatalogRepository? = null,
    ) = MicrosoftTodoViewModel(
        repository = todoRepository,
        destinationController =
            MicrosoftTodoImportDestinationController(
                boardRepository,
                workspaceRepository,
                columns,
                workspaces,
                boards,
            ),
        sessionRepository = sessionRepository,
        environment =
            EnvironmentConfig(
                name = "development",
                apiBaseUrl = "http://10.0.2.2:5002/",
                webBaseUrl = "http://10.0.2.2:5173/",
                applicationId = "com.johnsontech.kanbantasker.debug",
                versionName = "test",
                playBillingEnabled = false,
            ),
        savedStateHandle = SavedStateHandle(),
    )

    private fun connectedStatus() =
        MicrosoftTodoStatus(
            isAvailable = true,
            requiresMicrosoftSignIn = false,
            isConnected = true,
            accountName = "person@example.com",
        )

    private fun todoTask(
        taskId: String,
        title: String,
    ) = MicrosoftTodoTask(
        externalListId = "list",
        externalListName = "List",
        externalTaskId = taskId,
        title = title,
    )

    private companion object {
        const val WORKSPACE_ID = 7
        const val SECOND_WORKSPACE_ID = 8
        const val BOARD_ID = 20
        const val SECOND_BOARD_ID = 21
    }
}
