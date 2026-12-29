package com.johnsontech.kanbantasker.feature.workspaces

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.model.WorkspaceExportDownloadLink
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

data class WorkspacesUiState(
    val items: List<Workspace> = emptyList(),
    val selectedId: Int? = null,
    val loading: Boolean = true,
    val mutating: Boolean = false,
    val error: AppError? = null,
    val editor: WorkspaceEditorState? = null,
    val exportJob: WorkspaceExportJob? = null,
    val exportDownloadLink: WorkspaceExportDownloadLink? = null,
    val deletionImpact: WorkspaceDeletionImpact? = null,
    val deletionConfirmation: String = "",
    val catalog: WorkspaceCatalogState = WorkspaceCatalogState(),
)

data class WorkspaceEditorState(
    val workspaceId: Int? = null,
    val draft: WorkspaceDraft = WorkspaceDraft(name = ""),
    val submitting: Boolean = false,
    val failure: AppError? = null,
)

@HiltViewModel
@Suppress("TooManyFunctions")
class WorkspacesViewModel
    @Inject
    constructor(
        private val repository: WorkspaceRepository,
        private val savedStateHandle: SavedStateHandle,
        catalogRepository: WorkspaceCatalogRepository,
    ) : ViewModel() {
        private val operation = MutableStateFlow(OperationState(editor = restoredEditor()))
        private val mutableState = MutableStateFlow(WorkspacesUiState())
        private var exportPolling: Job? = null
        private var editorOwner: String? = savedStateHandle[EDITOR_OWNER_KEY]
        private var ownerGeneration = 0L
        private var operationGeneration = 0L
        private val catalog = WorkspaceCatalogPaging(catalogRepository, viewModelScope, ::onCatalogOwner)
        val state: StateFlow<WorkspacesUiState> = mutableState.asStateFlow()

        init {
            viewModelScope.launch {
                combine(catalog.state, repository.selectedWorkspaceId, operation) { page, selected, current ->
                    WorkspacesUiState(
                        items = page.items,
                        selectedId = selected,
                        loading = page.loading && page.items.isEmpty(),
                        mutating = current.mutating,
                        error = current.error ?: page.error,
                        catalog = page,
                        editor = current.editor,
                        exportJob = current.exportJob,
                        exportDownloadLink = current.exportDownloadLink,
                        deletionImpact = current.deletionImpact,
                        deletionConfirmation = current.deletionConfirmation,
                    )
                }.collect(mutableState::emit)
            }
        }

        fun refresh() = catalog.refresh()

        fun search(query: String) = catalog.search(query)

        fun loadMore() = catalog.loadMore()

        fun loadEarlier() = catalog.loadEarlier()

        fun observe(viewport: com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceViewport) = catalog.observe(viewport)

        fun startOfList() = catalog.startOfList()

        fun rememberViewport(viewport: WorkspaceViewport) = catalog.rememberViewport(viewport)

        fun select(id: Int) = runOperation { repository.select(id) }

        fun openCreateEditor() {
            updateEditor(
                WorkspaceEditorState(
                    draft = WorkspaceDraft(name = ""),
                ),
            )
        }

        fun openEditEditor(workspace: Workspace) {
            updateEditor(
                WorkspaceEditorState(
                    workspaceId = workspace.id,
                    draft = WorkspaceDraft(workspace.name, workspace.description),
                ),
            )
        }

        fun setEditorName(value: String) {
            updateEditorDraft { it.copy(name = value) }
        }

        fun setEditorDescription(value: String) {
            updateEditorDraft { it.copy(description = value) }
        }

        fun dismissEditor() {
            if (operation.value.editor?.submitting == true) return
            updateEditor(null)
        }

        fun saveEditor() {
            val editor = operation.value.editor ?: return
            val draft = editor.draft.copy(name = editor.draft.name.trim(), description = editor.draft.description.trim())
            if (draft.name.isBlank()) {
                updateEditor(editor.copy(failure = AppError.Validation("Enter a workspace name.")))
                return
            }
            runEditorOperation(editor.workspaceId, draft)
        }

        fun retryEditor() {
            saveEditor()
        }

        fun archive(id: Int) = runOperation { repository.archive(id) }

        fun restore(id: Int) = runOperation { repository.restore(id) }

        fun export(id: Int) {
            exportPolling?.cancel()
            val attempt = beginOperation()
            val exportOwner = editorOwner ?: return
            viewModelScope.launch {
                if (!ownsOperation(attempt)) return@launch
                operation.value = freshOperationState(mutating = true)
                val result = repository.startExport(id)
                if (!ownsOperation(attempt)) return@launch
                when (result) {
                    is Outcome.Success -> {
                        savedStateHandle[EXPORT_ID_KEY] = result.value.id
                        savedStateHandle[EXPORT_OWNER_KEY] = exportOwner
                        operation.value = freshOperationState(exportJob = result.value)
                        pollExport(result.value.id, attempt)
                    }
                    is Outcome.Failure -> operation.value = freshOperationState(error = result.error)
                }
            }
        }

        fun requestExportDownload() {
            val job = operation.value.exportJob ?: return
            if (!job.status.equals("completed", true)) return
            val attempt = beginOperation()
            viewModelScope.launch {
                if (!ownsOperation(attempt)) return@launch
                operation.value = operation.value.copy(mutating = true, error = null)
                val result = repository.exportDownloadLink(job.id)
                if (!ownsOperation(attempt) || operation.value.exportJob?.id != job.id) return@launch
                when (result) {
                    is Outcome.Success ->
                        operation.value =
                            operation.value.copy(
                                mutating = false,
                                exportDownloadLink = result.value,
                            )
                    is Outcome.Failure ->
                        operation.value =
                            operation.value.copy(
                                mutating = false,
                                error = result.error,
                            )
                }
            }
        }

        fun consumeExportDownload() {
            operation.value = operation.value.copy(exportDownloadLink = null)
        }

        fun cancelExport() {
            val job = operation.value.exportJob ?: return
            exportPolling?.cancel()
            val attempt = beginOperation()
            viewModelScope.launch {
                if (!ownsOperation(attempt)) return@launch
                operation.value = operation.value.copy(mutating = true, error = null)
                val result = repository.cancelExport(job.id)
                if (!ownsOperation(attempt) || operation.value.exportJob?.id != job.id) return@launch
                when (result) {
                    is Outcome.Success ->
                        operation.value =
                            operation.value.copy(
                                mutating = false,
                                exportJob = job.copy(status = "canceled"),
                            )
                    is Outcome.Failure ->
                        operation.value =
                            operation.value.copy(
                                mutating = false,
                                error = result.error,
                            )
                }
            }
        }

        fun dismissExport() {
            operationGeneration++
            exportPolling?.cancel()
            forgetExport()
            operation.value = operation.value.copy(mutating = false, exportJob = null, exportDownloadLink = null)
        }

        fun requestPermanentDeletion(id: Int) {
            val attempt = beginOperation()
            viewModelScope.launch {
                if (!ownsOperation(attempt)) return@launch
                operation.value = operation.value.copy(mutating = true, error = null)
                val result = repository.deletionImpact(id)
                if (!ownsOperation(attempt)) return@launch
                operation.value =
                    when (result) {
                        is Outcome.Success ->
                            operation.value.copy(
                                mutating = false,
                                deletionImpact = result.value,
                                deletionConfirmation = "",
                            )
                        is Outcome.Failure -> operation.value.copy(mutating = false, error = result.error)
                    }
            }
        }

        fun setDeletionConfirmation(value: String) {
            operation.value = operation.value.copy(deletionConfirmation = value, error = null)
        }

        fun confirmPermanentDeletion() {
            val impact = operation.value.deletionImpact ?: return
            val confirmation = operation.value.deletionConfirmation
            if (confirmation != impact.workspaceName) {
                operation.value =
                    operation.value.copy(
                        error = AppError.Validation("Type the archived workspace name exactly to delete it permanently."),
                    )
                return
            }
            val attempt = beginOperation()
            viewModelScope.launch {
                if (!ownsOperation(attempt)) return@launch
                operation.value = operation.value.copy(mutating = true, error = null)
                val result = repository.deletePermanently(impact.workspaceId, confirmation)
                if (!ownsOperation(attempt)) return@launch
                operation.value =
                    when (result) {
                        is Outcome.Success -> freshOperationState().also { catalog.refresh() }
                        is Outcome.Failure -> operation.value.copy(mutating = false, error = result.error)
                    }
            }
        }

        fun dismissPermanentDeletion() {
            if (operation.value.mutating) return
            operationGeneration++
            operation.value =
                operation.value.copy(
                    deletionImpact = null,
                    deletionConfirmation = "",
                    error = null,
                )
        }

        fun clearError() {
            operation.value =
                operation.value.copy(
                    error = null,
                    editor = operation.value.editor?.copy(failure = null),
                )
        }

        private fun runOperation(
            loading: Boolean = false,
            block: suspend () -> Outcome<*>,
        ) {
            val attempt = beginOperation()
            viewModelScope.launch {
                if (!ownsOperation(attempt)) return@launch
                operation.value = freshOperationState(loading = loading, mutating = !loading)
                val outcome = block()
                if (!ownsOperation(attempt)) return@launch
                operation.value =
                    when (outcome) {
                        is Outcome.Success -> freshOperationState().also { catalog.refresh() }
                        is Outcome.Failure -> freshOperationState(error = outcome.error)
                    }
            }
        }

        private fun freshOperationState(
            loading: Boolean = false,
            mutating: Boolean = false,
            error: AppError? = null,
            exportJob: WorkspaceExportJob? = null,
        ): OperationState =
            OperationState(
                loading = loading,
                mutating = mutating,
                error = error,
                editor = operation.value.editor,
                exportJob = exportJob,
            )

        private fun runEditorOperation(
            workspaceId: Int?,
            draft: WorkspaceDraft,
        ) {
            viewModelScope.launch {
                val capturedOwner = ownerGeneration
                operation.value =
                    operation.value.copy(
                        editor = operation.value.editor?.copy(draft = draft, submitting = true, failure = null),
                    )
                val outcome = saveWorkspace(workspaceId, draft)
                if (capturedOwner == ownerGeneration) applyEditorOutcome(workspaceId, draft, outcome)
            }
        }

        private suspend fun saveWorkspace(
            workspaceId: Int?,
            draft: WorkspaceDraft,
        ): Outcome<*> =
            if (workspaceId == null) {
                repository.create(draft)
            } else {
                repository.update(workspaceId, draft)
            }

        private fun applyEditorOutcome(
            workspaceId: Int?,
            draft: WorkspaceDraft,
            outcome: Outcome<*>,
        ) {
            val current = operation.value.editor?.takeIf { it.ownsSubmission(workspaceId, draft) } ?: return
            when (outcome) {
                is Outcome.Success -> {
                    updateEditor(null)
                    catalog.refresh()
                }
                is Outcome.Failure -> updateEditor(current.copy(submitting = false, failure = outcome.error))
            }
        }

        private fun updateEditorDraft(transform: (WorkspaceDraft) -> WorkspaceDraft) {
            val editor = operation.value.editor ?: return
            updateEditor(editor.copy(draft = transform(editor.draft)))
        }

        private fun updateEditor(editor: WorkspaceEditorState?) {
            operation.value = operation.value.copy(editor = editor)
            persistEditor(editor)
        }

        private fun persistEditor(editor: WorkspaceEditorState?) {
            if (editor == null) {
                savedStateHandle.remove<Int>(EDITOR_WORKSPACE_ID_KEY)
                savedStateHandle.remove<Boolean>(EDITOR_OPEN_KEY)
                savedStateHandle.remove<String>(EDITOR_NAME_KEY)
                savedStateHandle.remove<String>(EDITOR_DESCRIPTION_KEY)
                savedStateHandle.remove<String>(EDITOR_OWNER_KEY)
                return
            }
            savedStateHandle[EDITOR_OPEN_KEY] = true
            savedStateHandle[EDITOR_WORKSPACE_ID_KEY] = editor.workspaceId
            savedStateHandle[EDITOR_NAME_KEY] = editor.draft.name
            savedStateHandle[EDITOR_DESCRIPTION_KEY] = editor.draft.description
            savedStateHandle[EDITOR_OWNER_KEY] = editorOwner
        }

        private fun onCatalogOwner(owner: CollectionOwner?) {
            ownerGeneration++
            operationGeneration++
            exportPolling?.cancel()
            val next = owner?.let { "${it.environment}:${it.accountId}" }
            if (next == null || next != editorOwner) {
                updateEditor(null)
            }
            operation.value = OperationState(editor = operation.value.editor)
            editorOwner = next
            if (next != null && next == savedStateHandle.get<String>(EXPORT_OWNER_KEY)) {
                savedStateHandle.get<String>(EXPORT_ID_KEY)?.let(::resumeExport)
            } else if (next != null) {
                forgetExport()
            }
        }

        private fun beginOperation(): OperationAttempt = OperationAttempt(ownerGeneration, ++operationGeneration)

        private fun ownsOperation(attempt: OperationAttempt): Boolean =
            attempt.owner == ownerGeneration && attempt.operation == operationGeneration && editorOwner != null

        private fun forgetExport() {
            savedStateHandle.remove<String>(EXPORT_ID_KEY)
            savedStateHandle.remove<String>(EXPORT_OWNER_KEY)
        }

        private fun restoredEditor(): WorkspaceEditorState? {
            if (savedStateHandle.get<Boolean>(EDITOR_OPEN_KEY) != true) return null
            return WorkspaceEditorState(
                workspaceId = savedStateHandle[EDITOR_WORKSPACE_ID_KEY],
                draft =
                    WorkspaceDraft(
                        name = savedStateHandle[EDITOR_NAME_KEY] ?: "",
                        description = savedStateHandle[EDITOR_DESCRIPTION_KEY] ?: "",
                    ),
            )
        }

        private fun pollExport(
            exportId: String,
            attempt: OperationAttempt,
        ) {
            exportPolling?.cancel()
            exportPolling =
                viewModelScope.launch {
                    while (isActive) {
                        delay(EXPORT_POLL_INTERVAL_MS)
                        if (!ownsOperation(attempt)) return@launch
                        val result = repository.exportJob(exportId)
                        if (!ownsOperation(attempt)) return@launch
                        when (result) {
                            is Outcome.Success -> {
                                if (operation.value.exportJob?.id != exportId) return@launch
                                operation.value = operation.value.copy(exportJob = result.value, error = null)
                                if (isTerminalExportStatus(result.value.status)) return@launch
                            }
                            is Outcome.Failure -> {
                                if (operation.value.exportJob?.id == exportId) {
                                    operation.value = operation.value.copy(error = result.error)
                                }
                                return@launch
                            }
                        }
                    }
                }
        }

        private fun resumeExport(exportId: String) {
            val attempt = beginOperation()
            viewModelScope.launch {
                if (!ownsOperation(attempt)) return@launch
                val result = repository.exportJob(exportId)
                if (!ownsOperation(attempt)) return@launch
                when (result) {
                    is Outcome.Success -> {
                        operation.value = operation.value.copy(exportJob = result.value, error = null)
                        if (!isTerminalExportStatus(result.value.status)) pollExport(exportId, attempt)
                    }
                    is Outcome.Failure -> {
                        if (result.error is AppError.NotFound ||
                            result.error is AppError.Access ||
                            result.error is AppError.Authentication
                        ) {
                            forgetExport()
                        }
                        operation.value = operation.value.copy(error = result.error)
                    }
                }
            }
        }

        private data class OperationAttempt(
            val owner: Long,
            val operation: Long,
        )

        private data class OperationState(
            val loading: Boolean = false,
            val mutating: Boolean = false,
            val error: AppError? = null,
            val editor: WorkspaceEditorState? = null,
            val exportJob: WorkspaceExportJob? = null,
            val exportDownloadLink: WorkspaceExportDownloadLink? = null,
            val deletionImpact: WorkspaceDeletionImpact? = null,
            val deletionConfirmation: String = "",
        )
    }

internal fun isTerminalExportStatus(status: String): Boolean = status.lowercase() in setOf("completed", "failed", "canceled", "expired")

private const val EXPORT_POLL_INTERVAL_MS = 1_500L
private const val EXPORT_ID_KEY = "workspace_export_id"
private const val EXPORT_OWNER_KEY = "workspace_export_owner"
private const val EDITOR_OPEN_KEY = "workspace_editor_open"
private const val EDITOR_WORKSPACE_ID_KEY = "workspace_editor_workspace_id"
private const val EDITOR_NAME_KEY = "workspace_editor_name"
private const val EDITOR_DESCRIPTION_KEY = "workspace_editor_description"
private const val EDITOR_OWNER_KEY = "workspace_editor_owner"

private fun WorkspaceEditorState.ownsSubmission(
    workspaceId: Int?,
    draft: WorkspaceDraft,
): Boolean = this.workspaceId == workspaceId && this.draft == draft && submitting
