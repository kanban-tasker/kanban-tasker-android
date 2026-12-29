package com.johnsontech.kanbantasker.session

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.model.WorkspaceExportDownloadLink
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class WorkspaceBootstrapperTest {
    @Test
    fun `empty account gets a selected default workspace before features load`() =
        runTest {
            val repository = FakeBootstrapWorkspaceRepository()
            val result = WorkspaceBootstrapper(repository).ensureActiveWorkspace(emptyList())

            assertTrue(result is Outcome.Success)
            assertEquals(1, repository.defaultRequests)
            assertEquals(41, repository.selectedWorkspaceId.value)
            assertEquals(listOf(41), repository.selectionRequests)
        }

    @Test
    fun `existing active workspace is selected without creating another one`() =
        runTest {
            val repository = FakeBootstrapWorkspaceRepository()
            val workspaces = listOf(Workspace(7, "Existing"))

            val result = WorkspaceBootstrapper(repository).ensureActiveWorkspace(workspaces)

            assertEquals(Outcome.Success(workspaces), result)
            assertTrue(repository.defaultRequests == 0)
            assertEquals(listOf(7), repository.selectionRequests)
        }

    @Test
    fun `archived-only account gets a new active workspace`() =
        runTest {
            val repository = FakeBootstrapWorkspaceRepository()
            val archived = Workspace(3, "Archived", archivedAt = InstantValue(Instant.EPOCH))

            val result = WorkspaceBootstrapper(repository).ensureActiveWorkspace(listOf(archived))

            assertTrue(result is Outcome.Success)
            assertEquals(1, repository.defaultRequests)
            assertEquals(41, repository.selectedWorkspaceId.value)
        }

    @Test
    fun `workspace creation failure prevents a ready selection`() =
        runTest {
            val repository =
                FakeBootstrapWorkspaceRepository().apply {
                    createResult = Outcome.Failure(AppError.Network("Workspace creation failed"))
                }

            val result = WorkspaceBootstrapper(repository).ensureActiveWorkspace(emptyList())

            assertTrue(result is Outcome.Failure)
            assertTrue(repository.selectionRequests.isEmpty())
            assertNull(repository.selectedWorkspaceId.value)
        }
}

private class FakeBootstrapWorkspaceRepository : WorkspaceRepository {
    private val selected = MutableStateFlow<Int?>(null)
    override val selectedWorkspaceId: StateFlow<Int?> = selected
    override val workspaces: Flow<List<Workspace>> = MutableStateFlow(emptyList())
    var defaultRequests = 0
    val selectionRequests = mutableListOf<Int>()
    var createResult: Outcome<Workspace> = Outcome.Success(Workspace(41, "Default Workspace"))

    override suspend fun refresh(): Outcome<List<Workspace>> = error("Not used")

    override suspend fun select(workspaceId: Int): Outcome<Unit> {
        selectionRequests += workspaceId
        selected.value = workspaceId
        return Outcome.Success(Unit)
    }

    override suspend fun create(draft: WorkspaceDraft): Outcome<Workspace> = error("Not used")

    override suspend fun ensureDefaultWorkspace(owner: CollectionOwner?): Outcome<Workspace> {
        defaultRequests++
        return createResult
    }

    override suspend fun update(
        workspaceId: Int,
        draft: WorkspaceDraft,
    ): Outcome<Workspace> = error("Not used")

    override suspend fun archive(workspaceId: Int): Outcome<Unit> = error("Not used")

    override suspend fun restore(workspaceId: Int): Outcome<Workspace> = error("Not used")

    override suspend fun deletionImpact(workspaceId: Int): Outcome<WorkspaceDeletionImpact> = error("Not used")

    override suspend fun deletePermanently(
        workspaceId: Int,
        confirmation: String,
    ): Outcome<Unit> = error("Not used")

    override suspend fun startExport(workspaceId: Int): Outcome<WorkspaceExportJob> = error("Not used")

    override suspend fun exportJob(exportId: String): Outcome<WorkspaceExportJob> = error("Not used")

    override suspend fun exportDownloadLink(exportId: String): Outcome<WorkspaceExportDownloadLink> = error("Not used")

    override suspend fun cancelExport(exportId: String): Outcome<Unit> = error("Not used")
}
