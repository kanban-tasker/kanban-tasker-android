package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import retrofit2.HttpException

internal class WorkspaceSelectionCoordinator(
    private val cache: DocumentCache,
    private val api: KanbanApiService,
    private val support: RepositorySupport,
    selection: SessionWorkspaceSelection,
) {
    val selectedId = selection.selectedId
    private val generation = selection.generation
    private val selectionLock = selection.lock

    suspend fun select(
        workspaceId: Int,
        owner: CollectionOwner?,
    ): Outcome<Unit> {
        val result =
            support.call(expectedOwner = owner) { operation ->
                val attempt =
                    synchronized(selectionLock) {
                        operation.ensureCurrent()
                        generation.advance()
                    }
                val selected = readSelection(operation, workspaceId, attempt)
                if (selected.id != workspaceId || selected.archivedAt != null) return@call WorkspaceSelectionResult.INVALID
                publish(operation, selected, attempt)
            }
        return when (result) {
            is Outcome.Failure -> result
            is Outcome.Success -> result.value.toOutcome()
        }
    }

    private suspend fun readSelection(
        operation: RepositoryOperation,
        workspaceId: Int,
        attempt: Long,
    ): Workspace =
        try {
            api.workspace(workspaceId)
        } catch (error: HttpException) {
            when (error.code()) {
                402, 403, 404 -> withdrawCurrent(operation, workspaceId, attempt)
            }
            throw error
        }

    suspend fun create(
        draft: WorkspaceDraft,
        owner: CollectionOwner?,
    ): Outcome<Workspace> =
        support.callMutationThenBestEffortRefresh(
            expectedOwner = owner,
            mutation = { api.createWorkspace(draft) },
            refresh = { operation, created ->
                operation.ensureCurrent()
                cache.put(operation.scope(), CachedDocumentType.WORKSPACE, created, Workspace.serializer(), created.id.toString())
                synchronized(selectionLock) {
                    operation.ensureCurrent()
                    selectedId.compareAndSet(null, created.id)
                }
            },
        )

    suspend fun mutateAndRefresh(block: suspend () -> Workspace): Outcome<Workspace> =
        support.callMutationThenBestEffortRefresh(
            mutation = { block() },
            refresh = { operation, _ -> refreshWorkspaceCache(api, cache, this, operation) },
        )

    fun currentAttempt(): Long = synchronized(selectionLock) { generation.current() }

    fun ownsAttempt(attempt: Long): Boolean = synchronized(selectionLock) { generation.owns(attempt) }

    fun withdrawCurrent(
        operation: RepositoryOperation,
        expectedId: Int?,
        attempt: Long,
    ): Long? {
        if (expectedId == null) return null
        operation.ensureCurrent()
        return synchronized(selectionLock) {
            operation.ensureCurrent()
            if (!generation.owns(attempt) || selectedId.value != expectedId) {
                null
            } else {
                // Retire old publications before null can trigger a reactive newer selection.
                val withdrawnAttempt = generation.advance()
                if (selectedId.compareAndSet(expectedId, null)) withdrawnAttempt else null
            }
        }
    }

    fun completeRefresh(
        operation: RepositoryOperation,
        expectedId: Int?,
        nextId: Int?,
        attempt: Long,
    ): Boolean =
        synchronized(selectionLock) {
            operation.ensureCurrent()
            generation.owns(attempt) && selectedId.compareAndSet(expectedId, nextId)
        }

    suspend fun publish(
        operation: RepositoryOperation,
        selected: Workspace,
        attempt: Long,
    ): WorkspaceSelectionResult {
        operation.ensureCurrent()
        if (!generation.owns(attempt)) return WorkspaceSelectionResult.SUPERSEDED
        val scope = operation.scope()
        cache.put(scope, CachedDocumentType.WORKSPACE, selected, Workspace.serializer(), selected.id.toString())
        operation.ensureCurrent()
        return synchronized(selectionLock) {
            operation.ensureCurrent()
            if (generation.owns(attempt)) {
                selectedId.value = selected.id
                WorkspaceSelectionResult.SELECTED
            } else {
                WorkspaceSelectionResult.SUPERSEDED
            }
        }
    }
}
