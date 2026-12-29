package com.johnsontech.kanbantasker.session

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.Workspace
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WorkspaceBootstrapper
    @Inject
    constructor(
        private val repository: WorkspaceRepository,
        private val catalog: WorkspaceCatalogRepository? = null,
    ) {
        // App admission and widget refresh share selection, but keep their own authorization checks.
        private val preparation = Mutex()

        suspend fun prepare(allowCreate: Boolean = true): Outcome<Unit> {
            val initiatingOwner = catalog?.collectionOwner?.first()
            return preparation.withLock {
                if (catalog == null) {
                    prepareCurrent(allowCreate)
                } else {
                    WorkspaceBootstrapSelection(repository, catalog).prepare(initiatingOwner, allowCreate)
                }
            }
        }

        private suspend fun prepareCurrent(allowCreate: Boolean): Outcome<Unit> =
            when (val result = repository.refresh()) {
                is Outcome.Failure -> result
                is Outcome.Success ->
                    when (val active = if (allowCreate) ensureActiveWorkspace(result.value) else selectActiveWorkspace(result.value)) {
                        is Outcome.Failure -> active
                        is Outcome.Success -> Outcome.Success(Unit)
                    }
            }

        suspend fun ensureActiveWorkspace(workspaces: List<Workspace>): Outcome<List<Workspace>> {
            val available =
                if (workspaces.none(Workspace::isActive)) {
                    createDefaultWorkspace(workspaces)
                } else {
                    Outcome.Success(workspaces)
                }
            return when (available) {
                is Outcome.Failure -> available
                is Outcome.Success -> selectActiveWorkspace(available.value)
            }
        }

        private suspend fun createDefaultWorkspace(workspaces: List<Workspace>): Outcome<List<Workspace>> =
            when (val result = repository.ensureDefaultWorkspace()) {
                is Outcome.Failure -> result
                is Outcome.Success -> Outcome.Success(workspaces.replaceOrAppend(result.value))
            }

        private suspend fun selectActiveWorkspace(workspaces: List<Workspace>): Outcome<List<Workspace>> {
            val active = workspaces.filter(Workspace::isActive)
            val selectedId = repository.selectedWorkspaceId.value
            if (active.any { it.id == selectedId }) return Outcome.Success(workspaces)
            val target =
                active.firstOrNull()
                    ?: return Outcome.Failure(AppError.Unexpected("No active workspace is available."))
            return when (val result = repository.select(target.id)) {
                is Outcome.Failure -> result
                is Outcome.Success -> Outcome.Success(workspaces)
            }
        }
    }

private fun Workspace.isActive(): Boolean = archivedAt == null

private fun List<Workspace>.replaceOrAppend(workspace: Workspace): List<Workspace> = filterNot { it.id == workspace.id } + workspace
