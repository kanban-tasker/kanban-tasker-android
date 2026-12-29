package com.johnsontech.kanbantasker.feature.workspaces

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.model.WorkspaceExportDownloadLink
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class WorkspacesViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `saved export id resumes authoritative status after process recreation`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val savedState = SavedStateHandle(mapOf("workspace_export_id" to EXPORT_ID, "workspace_export_owner" to "test:1"))
            val viewModel = WorkspacesViewModel(repository, savedState, FakeWorkspaceCatalog())

            advanceUntilIdle()

            assertEquals(EXPORT_ID, repository.requestedExportId)
            assertEquals(
                "completed",
                viewModel.state.value.exportJob
                    ?.status,
            )
        }

    @Test
    fun `export restoration waits for owner and rejects unowned legacy or other account metadata`() =
        runTest(dispatcher) {
            for (savedOwner in listOf(null, "test:2")) {
                val repository = FakeWorkspaceRepository()
                val saved = SavedStateHandle(mapOf("workspace_export_id" to EXPORT_ID, "workspace_export_owner" to savedOwner))
                val catalog = FakeWorkspaceCatalog().also { it.collectionOwner.value = null }
                val viewModel = WorkspacesViewModel(repository, saved, catalog)
                advanceUntilIdle()
                assertEquals(null, repository.requestedExportId)
                catalog.collectionOwner.value =
                    com.johnsontech.kanbantasker.core.model
                        .CollectionOwner("test", 1, 1, 1)
                advanceUntilIdle()
                assertEquals(null, repository.requestedExportId)
                assertEquals(null, viewModel.state.value.exportJob)
                assertEquals(null, saved.get<String>("workspace_export_id"))
            }
        }

    @Test
    fun `temporary access loss hides export but same owner resumes retained checkpoint`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val saved = SavedStateHandle(mapOf("workspace_export_id" to EXPORT_ID, "workspace_export_owner" to "test:1"))
            val catalog = FakeWorkspaceCatalog()
            val viewModel = WorkspacesViewModel(repository, saved, catalog)
            advanceUntilIdle()
            val owner = requireNotNull(catalog.collectionOwner.value)
            catalog.collectionOwner.value = null
            advanceUntilIdle()
            assertEquals(null, viewModel.state.value.exportJob)
            assertEquals(EXPORT_ID, saved.get<String>("workspace_export_id"))
            repository.requestedExportId = null
            catalog.collectionOwner.value = owner.copy(accessGeneration = 2)
            advanceUntilIdle()
            assertEquals(EXPORT_ID, repository.requestedExportId)
            assertEquals(
                EXPORT_ID,
                viewModel.state.value.exportJob
                    ?.id,
            )
        }

    @Test
    fun `late export begin and deletion impact cannot cross account generation`() =
        runTest(dispatcher) {
            for (export in listOf(true, false)) {
                val repository = FakeWorkspaceRepository()
                val gate = CompletableDeferred<Unit>()
                repository.beforeResult = { gate.await() }
                val saved = SavedStateHandle()
                val catalog = FakeWorkspaceCatalog()
                val viewModel = WorkspacesViewModel(repository, saved, catalog)
                advanceUntilIdle()
                if (export) viewModel.export(9) else viewModel.requestPermanentDeletion(9)
                advanceUntilIdle()
                catalog.collectionOwner.value = catalog.collectionOwner.value?.copy(accountId = 2)
                advanceUntilIdle()
                gate.complete(Unit)
                advanceUntilIdle()
                assertEquals(null, viewModel.state.value.exportJob)
                assertEquals(null, viewModel.state.value.deletionImpact)
                assertEquals(null, viewModel.state.value.error)
                assertEquals(false, viewModel.state.value.mutating)
                assertEquals(null, saved.get<String>("workspace_export_id"))
            }
        }

    @Test
    fun `dismissed export resume cannot restore old job or late error`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val gate = CompletableDeferred<Unit>()
            repository.beforeResult = { gate.await() }
            val saved = SavedStateHandle(mapOf("workspace_export_id" to EXPORT_ID, "workspace_export_owner" to "test:1"))
            val viewModel = WorkspacesViewModel(repository, saved, FakeWorkspaceCatalog())
            advanceUntilIdle()
            viewModel.dismissExport()
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(null, viewModel.state.value.exportJob)
            assertEquals(null, viewModel.state.value.error)
            assertEquals(null, saved.get<String>("workspace_export_id"))
        }

    @Test
    fun `late export cancel and download cannot publish after account changes`() =
        runTest(dispatcher) {
            for (cancel in listOf(true, false)) {
                val repository = FakeWorkspaceRepository()
                val saved = SavedStateHandle(mapOf("workspace_export_id" to EXPORT_ID, "workspace_export_owner" to "test:1"))
                val catalog = FakeWorkspaceCatalog()
                val viewModel = WorkspacesViewModel(repository, saved, catalog)
                advanceUntilIdle()
                val gate = CompletableDeferred<Unit>()
                repository.beforeResult = { gate.await() }
                if (cancel) viewModel.cancelExport() else viewModel.requestExportDownload()
                advanceUntilIdle()
                catalog.collectionOwner.value = catalog.collectionOwner.value?.copy(accountId = 2)
                advanceUntilIdle()
                gate.complete(Unit)
                advanceUntilIdle()
                assertEquals(null, viewModel.state.value.exportJob)
                assertEquals(null, viewModel.state.value.exportDownloadLink)
                assertEquals(null, viewModel.state.value.error)
                assertEquals(null, saved.get<String>("workspace_export_owner"))
            }
        }

    @Test
    fun `late confirmed deletion failure cannot replace next owner state`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val catalog = FakeWorkspaceCatalog()
            val viewModel = WorkspacesViewModel(repository, SavedStateHandle(), catalog)
            advanceUntilIdle()
            viewModel.requestPermanentDeletion(9)
            advanceUntilIdle()
            viewModel.setDeletionConfirmation("Archived workspace")
            val gate = CompletableDeferred<Unit>()
            repository.beforeResult = { gate.await() }
            repository.deleteResult = Outcome.Failure(AppError.Access("Old account error"))
            viewModel.confirmPermanentDeletion()
            advanceUntilIdle()
            catalog.collectionOwner.value = catalog.collectionOwner.value?.copy(accountId = 2)
            advanceUntilIdle()
            gate.complete(Unit)
            advanceUntilIdle()
            assertEquals(null, viewModel.state.value.deletionImpact)
            assertEquals(null, viewModel.state.value.error)
            assertEquals(false, viewModel.state.value.mutating)
        }

    @Test
    fun `permanent deletion loads impact and requires exact workspace name`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val viewModel = WorkspacesViewModel(repository, SavedStateHandle(), FakeWorkspaceCatalog())
            advanceUntilIdle()

            viewModel.requestPermanentDeletion(9)
            advanceUntilIdle()

            assertEquals(
                "Archived workspace",
                viewModel.state.value.deletionImpact
                    ?.workspaceName,
            )

            viewModel.setDeletionConfirmation("archived workspace")
            viewModel.confirmPermanentDeletion()
            advanceUntilIdle()

            assertEquals(null, repository.deletedWorkspaceId)
            assertEquals(
                "Type the archived workspace name exactly to delete it permanently.",
                viewModel.state.value.error
                    ?.message,
            )

            viewModel.setDeletionConfirmation("Archived workspace")
            viewModel.confirmPermanentDeletion()
            advanceUntilIdle()

            assertEquals(9, repository.deletedWorkspaceId)
            assertEquals("Archived workspace", repository.deletionConfirmation)
            assertEquals(null, viewModel.state.value.deletionImpact)
        }

    @Test
    fun `editor retains draft and typed failure then closes after confirmed success`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val denied =
                AppError.FeatureDenied(
                    message = "Free plans support one workspace.",
                    feature = "max_workspaces",
                    billingState = "active",
                )
            repository.createResult = Outcome.Failure(denied)
            val viewModel = WorkspacesViewModel(repository, SavedStateHandle(), FakeWorkspaceCatalog())
            advanceUntilIdle()

            viewModel.openCreateEditor()
            viewModel.setEditorName("Second workspace")
            viewModel.setEditorDescription("Draft description")
            viewModel.saveEditor()
            advanceUntilIdle()

            val failedEditor = requireNotNull(viewModel.state.value.editor)
            assertEquals(denied, failedEditor.failure)
            assertEquals("Second workspace", failedEditor.draft.name)
            assertEquals("Draft description", failedEditor.draft.description)
            assertEquals(false, failedEditor.submitting)
            assertEquals(null, viewModel.state.value.error)

            viewModel.setEditorName("Second workspace revised")
            viewModel.setEditorDescription("Revised description")
            advanceUntilIdle()

            val revisedEditor = requireNotNull(viewModel.state.value.editor)
            assertEquals(denied, revisedEditor.failure)
            assertEquals("Second workspace revised", revisedEditor.draft.name)
            assertEquals("Revised description", revisedEditor.draft.description)

            viewModel.clearError()
            advanceUntilIdle()

            val dismissedEditor = requireNotNull(viewModel.state.value.editor)
            assertEquals(null, dismissedEditor.failure)
            assertEquals("Second workspace revised", dismissedEditor.draft.name)

            repository.createResult = Outcome.Success(Workspace(12, "Second workspace", role = "Owner"))
            viewModel.retryEditor()
            advanceUntilIdle()

            assertEquals(null, viewModel.state.value.editor)
            assertEquals(
                WorkspaceDraft("Second workspace revised", "Revised description"),
                repository.createdDraft,
            )
        }

    @Test
    fun `workspace editor draft restores from saved state`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val savedState = SavedStateHandle()
            val first = WorkspacesViewModel(repository, savedState, FakeWorkspaceCatalog())
            advanceUntilIdle()

            first.openCreateEditor()
            first.setEditorName("Restored workspace")
            first.setEditorDescription("Still here")

            val recreated = WorkspacesViewModel(repository, savedState, FakeWorkspaceCatalog())
            advanceUntilIdle()

            assertEquals(
                "Restored workspace",
                recreated.state.value.editor
                    ?.draft
                    ?.name,
            )
            assertEquals(
                "Still here",
                recreated.state.value.editor
                    ?.draft
                    ?.description,
            )
        }

    @Test
    fun `catalog refresh keeps draft but account replacement clears persisted draft`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val savedState = SavedStateHandle()
            val catalog = FakeWorkspaceCatalog()
            val viewModel = WorkspacesViewModel(repository, savedState, catalog)
            advanceUntilIdle()
            viewModel.openCreateEditor()
            viewModel.setEditorName("Private draft")
            viewModel.refresh()
            advanceUntilIdle()
            assertEquals(
                "Private draft",
                viewModel.state.value.editor
                    ?.draft
                    ?.name,
            )
            catalog.collectionOwner.value = catalog.collectionOwner.value?.copy(accountId = 2)
            advanceUntilIdle()
            assertEquals(null, viewModel.state.value.editor)
            assertEquals(null, savedState.get<String>("workspace_editor_name"))
        }

    @Test
    fun `restored draft from another owner is not displayed`() =
        runTest(dispatcher) {
            val state =
                SavedStateHandle(
                    mapOf(
                        "workspace_editor_open" to true,
                        "workspace_editor_owner" to "test:99",
                        "workspace_editor_name" to "Another account draft",
                    ),
                )
            val viewModel = WorkspacesViewModel(FakeWorkspaceRepository(), state, FakeWorkspaceCatalog())
            advanceUntilIdle()
            assertEquals(null, viewModel.state.value.editor)
        }

    @Test
    fun `loaded mutation error is explicitly consumed`() =
        runTest(dispatcher) {
            val repository = FakeWorkspaceRepository()
            val denied = AppError.FeatureDenied("Upgrade required", "workspace_access", "required")
            repository.archiveResult = Outcome.Failure(denied)
            val viewModel = WorkspacesViewModel(repository, SavedStateHandle(), FakeWorkspaceCatalog())
            advanceUntilIdle()

            viewModel.archive(9)
            advanceUntilIdle()
            assertEquals(denied, viewModel.state.value.error)

            viewModel.clearError()
            advanceUntilIdle()
            assertEquals(null, viewModel.state.value.error)
        }
}

private class FakeWorkspaceRepository : WorkspaceRepository {
    private val mutableWorkspaces = MutableStateFlow<List<Workspace>>(emptyList())
    override val workspaces: Flow<List<Workspace>> = mutableWorkspaces
    override val selectedWorkspaceId: StateFlow<Int?> = MutableStateFlow(null)
    var requestedExportId: String? = null
    var deletedWorkspaceId: Int? = null
    var deletionConfirmation: String? = null
    var createResult: Outcome<Workspace> = Outcome.Success(Workspace(10, "Created", role = "Owner"))
    var archiveResult: Outcome<Unit> = Outcome.Success(Unit)
    var createdDraft: WorkspaceDraft? = null
    var beforeResult: suspend () -> Unit = {}
    var deleteResult: Outcome<Unit> = Outcome.Success(Unit)

    override suspend fun refresh(): Outcome<List<Workspace>> = Outcome.Success(emptyList())

    override suspend fun select(workspaceId: Int): Outcome<Unit> = error("Not used")

    override suspend fun create(draft: WorkspaceDraft): Outcome<Workspace> {
        createdDraft = draft
        return createResult
    }

    override suspend fun update(
        workspaceId: Int,
        draft: WorkspaceDraft,
    ): Outcome<Workspace> = error("Not used")

    override suspend fun archive(workspaceId: Int): Outcome<Unit> = archiveResult

    override suspend fun restore(workspaceId: Int): Outcome<Workspace> = error("Not used")

    override suspend fun deletionImpact(workspaceId: Int): Outcome<WorkspaceDeletionImpact> {
        beforeResult()
        return Outcome.Success(
            WorkspaceDeletionImpact(
                workspaceId = workspaceId,
                workspaceName = "Archived workspace",
                archivedAt = InstantValue(Instant.parse("2026-08-01T12:00:00Z")),
                boardCount = 2,
                taskCount = 7,
            ),
        )
    }

    override suspend fun deletePermanently(
        workspaceId: Int,
        confirmation: String,
    ): Outcome<Unit> {
        beforeResult()
        deletedWorkspaceId = workspaceId
        deletionConfirmation = confirmation
        return deleteResult
    }

    override suspend fun startExport(workspaceId: Int): Outcome<WorkspaceExportJob> {
        beforeResult()
        return Outcome.Success(completedExport(EXPORT_ID))
    }

    override suspend fun exportJob(exportId: String): Outcome<WorkspaceExportJob> {
        requestedExportId = exportId
        beforeResult()
        return Outcome.Success(completedExport(exportId))
    }

    override suspend fun exportDownloadLink(exportId: String): Outcome<WorkspaceExportDownloadLink> {
        beforeResult()
        return Outcome.Failure(AppError.Access("Old download error"))
    }

    override suspend fun cancelExport(exportId: String): Outcome<Unit> {
        beforeResult()
        return Outcome.Failure(AppError.Access("Old cancel error"))
    }
}

private fun completedExport(id: String) =
    WorkspaceExportJob(
        id = id,
        workspaceId = 9,
        status = "completed",
        sizeBytes = 4_096,
        createdAt = InstantValue(Instant.parse("2026-08-01T12:00:00Z")),
        completedAt = InstantValue(Instant.parse("2026-08-01T12:01:00Z")),
        expiresAt = InstantValue(Instant.parse("2026-08-02T12:00:00Z")),
    )

private const val EXPORT_ID = "f98f92b2-9ccd-4a90-a520-a126ffdb56df"
