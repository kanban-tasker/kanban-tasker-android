package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceExportRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.workspaceBootstrapRetryDelay
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import retrofit2.HttpException
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Singleton
class DefaultWorkspaceRepository
    @Inject
    constructor(
        private val sessionRepository: SessionRepository,
        private val accessRepository: AccessRepository,
        private val cache: DocumentCache,
        private val api: KanbanApiService,
        private val support: RepositorySupport,
        sessionSelection: SessionWorkspaceSelection,
    ) : WorkspaceRepository,
        WorkspaceExportRepository by WorkspaceExportDataSource(api, support) {
        private val selection = WorkspaceSelectionCoordinator(cache, api, support, sessionSelection)
        override val selectedWorkspaceId: StateFlow<Int?> = selection.selectedId.asStateFlow()

        override val workspaces: Flow<List<Workspace>> =
            combine(
                sessionRepository.state,
                accessRepository.state,
                selectedWorkspaceId,
            ) { session, access, selected -> Triple(session, access, selected) }
                .flatMapLatest { (session, access, selected) ->
                    val user = (session as? SessionState.Authenticated)?.user
                    if (user == null || access !is AccessState.Granted || selected == null) {
                        flowOf(emptyList())
                    } else {
                        val scope = support.scopeFor(user.id)
                        cache.observeKey(scope, CachedDocumentType.WORKSPACE, Workspace.serializer(), selected.toString())
                    }
                }

        override suspend fun refresh(): Outcome<List<Workspace>> =
            support.call { operation ->
                refreshWorkspaceCache(api, cache, selection, operation)
            }

        override suspend fun select(workspaceId: Int): Outcome<Unit> = selection.select(workspaceId, null)

        override suspend fun selectOwned(
            owner: CollectionOwner,
            workspaceId: Int,
        ): Outcome<Unit> = selection.select(workspaceId, owner)

        override suspend fun create(draft: WorkspaceDraft): Outcome<Workspace> = selection.create(draft, null)

        override suspend fun ensureDefaultWorkspace(owner: CollectionOwner?): Outcome<Workspace> =
            support.call(expectedOwner = owner) { operation ->
                try {
                    api.ensureDefaultWorkspace()
                } catch (error: HttpException) {
                    val wait = error.workspaceBootstrapRetryDelay() ?: throw error
                    delay(wait)
                    operation.ensureCurrent()
                    api.ensureDefaultWorkspace()
                }
            }

        override suspend fun update(
            workspaceId: Int,
            draft: WorkspaceDraft,
        ): Outcome<Workspace> =
            selection.mutateAndRefresh {
                api.updateWorkspace(workspaceId, draft)
            }

        override suspend fun archive(workspaceId: Int): Outcome<Unit> =
            support.call { operation ->
                api.archiveWorkspace(workspaceId)
                refreshWorkspaceCache(api, cache, selection, operation)
                Unit
            }

        override suspend fun restore(workspaceId: Int): Outcome<Workspace> =
            selection.mutateAndRefresh {
                api.restoreWorkspace(workspaceId)
            }

        override suspend fun deletionImpact(workspaceId: Int): Outcome<WorkspaceDeletionImpact> =
            support.call { api.workspaceDeletionImpact(workspaceId) }

        override suspend fun deletePermanently(
            workspaceId: Int,
            confirmation: String,
        ): Outcome<Unit> {
            val checked =
                support.call { operation ->
                    val impact = api.workspaceDeletionImpact(workspaceId)
                    operation.ensureCurrent()
                    if (confirmation != impact.workspaceName) {
                        false
                    } else {
                        api.deleteWorkspace(workspaceId)
                        refreshWorkspaceCache(api, cache, selection, operation)
                        true
                    }
                }
            return when (checked) {
                is Outcome.Success ->
                    if (checked.value) {
                        Outcome.Success(Unit)
                    } else {
                        Outcome.Failure(
                            AppError.Validation("Type the archived workspace name exactly to delete it permanently."),
                        )
                    }
                is Outcome.Failure -> checked
            }
        }
    }

internal enum class WorkspaceSelectionResult {
    SELECTED,
    INVALID,
    SUPERSEDED,
    ;

    fun toOutcome(): Outcome<Unit> =
        when (this) {
            SELECTED -> Outcome.Success(Unit)
            INVALID -> Outcome.Failure(AppError.Validation("Select an active workspace."))
            SUPERSEDED -> Outcome.Failure(AppError.Conflict("A newer workspace selection replaced this request."))
        }
}

internal suspend fun refreshWorkspaceCache(
    api: KanbanApiService,
    cache: DocumentCache,
    selection: WorkspaceSelectionCoordinator,
    operation: RepositoryOperation,
): List<Workspace> {
    var attempt = selection.currentAttempt()
    var expectedId = selection.selectedId.value
    val selected =
        try {
            WorkspaceContextReader(api).read(expectedId) {
                selection.withdrawCurrent(operation, expectedId, attempt)?.let { withdrawnAttempt ->
                    attempt = withdrawnAttempt
                    expectedId = null
                }
            }
        } catch (error: HttpException) {
            if (error.code() == 403 || error.code() == 402) selection.withdrawCurrent(operation, expectedId, attempt)
            throw error
        }
    operation.ensureCurrent()
    if (selection.ownsAttempt(attempt) && selected != null) {
        cache.put(operation.scope(), CachedDocumentType.WORKSPACE, selected, Workspace.serializer(), selected.id.toString())
    }
    operation.ensureCurrent()
    selection.completeRefresh(operation, expectedId, selected?.id, attempt)
    return listOfNotNull(selected)
}
