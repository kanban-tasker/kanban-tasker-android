package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AttachmentTransferRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.TaskMutationKind
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignal
import com.johnsontech.kanbantasker.core.domain.TaskMutationSignals
import com.johnsontech.kanbantasker.core.model.AttachmentTransfer
import com.johnsontech.kanbantasker.core.model.AttachmentTransferPhase
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class TaskEditorStateStore(
    private val onStateChanged: (TaskEditorUiState) -> Unit = {},
) {
    private val mutableState = MutableStateFlow(TaskEditorUiState())

    val generation = GenerationGuard()
    val state: StateFlow<TaskEditorUiState> = mutableState.asStateFlow()
    val value: TaskEditorUiState get() = mutableState.value

    fun replace(value: TaskEditorUiState) {
        mutableState.value = value
        onStateChanged(value)
    }

    fun update(transform: TaskEditorUiState.() -> TaskEditorUiState) {
        mutableState.value = mutableState.value.transform()
        onStateChanged(mutableState.value)
    }
}

internal class TaskEditorLifecycleController(
    private val repository: BoardRepository,
    private val listCopy: TaskEditorListCopyController,
    private val mutationSignals: TaskMutationSignals,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
    private val onTaskSaved: (CollectionOwner, Long) -> Unit,
) {
    fun handle(action: TaskEditorAction.Lifecycle) {
        if (handleExitAction(action)) return
        handleMutationAction(action)
    }

    private fun handleExitAction(action: TaskEditorAction.Lifecycle): Boolean {
        when (action) {
            TaskEditorAction.RequestClose -> requestClose()
            TaskEditorAction.KeepEditing -> store.update { copy(exitConfirmationVisible = false) }
            TaskEditorAction.DiscardAndClose ->
                store.update { copy(exitConfirmationVisible = false, closeRequested = true) }
            TaskEditorAction.CloseHandled -> store.update { copy(closeRequested = false) }
            TaskEditorAction.SavedHandled -> store.update { copy(saved = false) }
            else -> return false
        }
        return true
    }

    private fun handleMutationAction(action: TaskEditorAction.Lifecycle) {
        when (action) {
            TaskEditorAction.Save -> save()
            is TaskEditorAction.ListCopy -> listCopy.handle(action.action)
            TaskEditorAction.DeleteTask -> deleteTask()
            TaskEditorAction.ClearError -> store.update { copy(failure = null, retryAction = null) }
            else -> Unit
        }
    }

    private fun deleteTask() {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val taskId = current.taskId ?: return
        if (current.lifecycleBusy || current.saving) return
        runLifecycleMutation(
            retryAction = TaskEditorAction.DeleteTask,
            operation = { repository.deleteTask(workspaceId, taskId) },
            onSuccess = {
                publishMutation(TaskMutationKind.TASK_DELETED, taskId, originBoardId, null)
                copy(lifecycleBusy = false, exitConfirmationVisible = false, closeRequested = true)
            },
        )
    }

    private fun requestClose() {
        val current = store.value
        if (current.hasBlockingOperation()) return
        store.update {
            if (isDirty) {
                copy(exitConfirmationVisible = true)
            } else {
                copy(closeRequested = true)
            }
        }
    }

    private fun TaskEditorUiState.hasBlockingOperation(): Boolean =
        when {
            saving -> true
            lifecycleBusy -> true
            auxiliaryBusy -> true
            attachmentBusy -> true
            else -> false
        }

    private fun save() {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        if (!current.canSave) return
        val owner = current.catalogs.owner ?: return
        val binding = current.catalogs.binding
        val token = store.generation.current()
        store.replace(
            current.copy(
                saving = true,
                saveUncertain = true,
                exitConfirmationVisible = false,
                failure = null,
                retryAction = null,
            ),
        )
        scope.launch {
            if (!store.generation.owns(token)) return@launch
            when (
                val result =
                    repository.saveOwnedTask(workspaceId, current.toDraft(), owner) {
                        store.ownsTaskSaveFrame(token, owner, binding)
                    }
            ) {
                is Outcome.Success ->
                    ifCurrent(token) {
                        publishMutation(
                            TaskMutationKind.TASK_SAVED,
                            result.value.id,
                            current.originBoardId,
                            result.value.boardId,
                        )
                        acceptTaskSaveReceipt(current, result.value, workspaceId)
                    }.also {
                        if (store.ownsTaskSaveActor(token, owner)) onTaskSaved(owner, token)
                    }
                is Outcome.Failure ->
                    ifCurrent(token) {
                        acceptTaskSaveFailure(result.error)
                    }
            }
        }
    }

    private fun <T> runLifecycleMutation(
        retryAction: TaskEditorAction.Lifecycle,
        operation: suspend () -> Outcome<T>,
        onSuccess: TaskEditorUiState.(T) -> TaskEditorUiState,
    ) {
        val token = store.generation.current()
        store.update { copy(lifecycleBusy = true, failure = null, retryAction = null, operationMessage = null) }
        scope.launch {
            when (val result = operation()) {
                is Outcome.Success -> ifCurrent(token) { onSuccess(result.value).copy(failure = null, retryAction = null) }
                is Outcome.Failure ->
                    ifCurrent(token) {
                        copy(lifecycleBusy = false, failure = result.error, retryAction = retryAction)
                    }
            }
        }
    }

    private fun ifCurrent(
        token: Long,
        transform: TaskEditorUiState.() -> TaskEditorUiState,
    ) {
        if (store.generation.owns(token)) store.update(transform)
    }

    private fun publishMutation(
        kind: TaskMutationKind,
        taskId: Int,
        originBoardId: Int?,
        destinationBoardId: Int?,
    ) {
        val workspaceId = store.value.workspaceId ?: return
        scope.launch {
            mutationSignals.publish(
                TaskMutationSignal(workspaceId, taskId, originBoardId, destinationBoardId, kind),
            )
        }
    }
}

private fun TaskEditorUiState.acceptTaskSaveFailure(error: com.johnsontech.kanbantasker.core.common.AppError): TaskEditorUiState {
    val uncertain = (error as? com.johnsontech.kanbantasker.core.common.AppError.Conflict)?.code == "task_save_uncertain"
    return copy(saving = false, saveUncertain = uncertain, failure = error, retryAction = TaskEditorAction.Save.takeUnless { uncertain })
}

private fun TaskEditorStateStore.ownsTaskSaveFrame(
    token: Long,
    owner: CollectionOwner,
    binding: Long,
): Boolean = generation.owns(token) && value.catalogs.owner == owner && value.catalogs.binding == binding && !value.catalogs.loading

private fun TaskEditorStateStore.ownsTaskSaveActor(
    token: Long,
    owner: CollectionOwner,
): Boolean = generation.owns(token) && value.catalogs.owner == owner

private fun TaskEditorUiState.acceptTaskSaveReceipt(
    sent: TaskEditorUiState,
    receipt: com.johnsontech.kanbantasker.core.model.KanbanTask,
    workspace: Int,
): TaskEditorUiState {
    val unchanged = currentDraftValues() == sent.currentDraftValues()
    return copy(
        boardId = if (unchanged) receipt.boardId else boardId,
        taskId = receipt.id,
        task = receipt.copy(steps = emptyList(), activityEntries = emptyList()),
        saving = false,
        saveUncertain = false,
        saved = unchanged,
        baseline = sent.currentDraftValues(),
        failure = null,
        retryAction = null,
        originBoardId = sent.originBoardId,
        operationMessage = if (unchanged) null else "Task saved. Your newer edits remain unsaved.",
        savedTaskIdentity =
            com.johnsontech.kanbantasker.core.model
                .QualifiedTaskIdentity(workspace, receipt.boardId, receipt.id),
    )
}

internal class TaskEditorAttachmentController(
    private val repository: BoardRepository,
    private val transfers: AttachmentTransferRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
) {
    private val batchStager = AttachmentBatchStager(transfers)
    private val window = TaskAttachmentWindow(repository, store, scope)

    fun bind(
        owner: CollectionOwner,
        token: Long,
    ) = window.configure(owner, token)

    fun close() = window.configure(null)

    fun observe() {
        scope.launch { transfers.transfers.collect(::handleTransferUpdate) }
    }

    fun handle(action: TaskEditorAction.Attachments) {
        when (action) {
            is TaskEditorAction.SelectAttachments -> selectAttachments(action.contentUris)
            is TaskEditorAction.RetryAttachment -> runMutation(action, operation = { transfers.retry(action.clientUploadId) })
            is TaskEditorAction.CancelAttachment -> runMutation(action, operation = { transfers.cancel(action.clientUploadId) })
            is TaskEditorAction.DeleteAttachment -> deleteAttachment(action)
            is TaskEditorAction.DownloadAttachment -> downloadAttachment(action)
            TaskEditorAction.RefreshAttachments -> refresh()
            is TaskEditorAction.ContinueAttachments,
            is TaskEditorAction.AttachmentViewport,
            -> window.handleViewportAction(action)
            TaskEditorAction.DownloadHandled ->
                store.update {
                    copy(downloadedAttachment = null, downloadedAttachmentDisposition = null)
                }
        }
    }

    fun refresh() = window.refresh()

    fun synchronizeVisibleTransfers() {
        handleTransferUpdate(transfers.transfers.value)
    }

    private fun selectAttachments(contentUris: List<String>) {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val taskId = current.taskId ?: return
        if (current.attachmentBusy || contentUris.isEmpty()) return
        val token = store.generation.current()
        val identity = current.attachmentCatalog.identity
        if (!ownsOperation(token, identity)) return
        store.update {
            copy(
                attachmentBusy = true,
                failure = null,
                retryAction = null,
                operationMessage = null,
            )
        }
        scope.launch {
            if (!ownsOperation(token, identity)) return@launch
            val result = batchStager.stage(workspaceId, taskId, contentUris)
            val failedUris = result.failures.map(AttachmentStageFailure::contentUri)
            if (!store.generation.owns(token)) return@launch
            store.update {
                copy(
                    attachmentBusy = false,
                    failure = result.failures.firstOrNull()?.error,
                    retryAction =
                        failedUris
                            .takeIf { it.isNotEmpty() }
                            ?.let(TaskEditorAction::SelectAttachments),
                    operationMessage = result.userMessage(),
                )
            }
        }
    }

    private fun deleteAttachment(action: TaskEditorAction.DeleteAttachment) {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val taskId = current.taskId ?: return
        if (current.attachmentBusy || !acceptsRow(action.attachmentId, action.windowIdentity)) return
        window.pin(action.attachmentId)
        runMutation(
            retryAction = action,
            operation = { transfers.delete(workspaceId, taskId, action.attachmentId) },
            onSuccess = {
                window.acknowledgedDelete(action.attachmentId)
                refresh()
            },
        )
    }

    private fun downloadAttachment(action: TaskEditorAction.DownloadAttachment) {
        val current = store.value
        val workspaceId = current.workspaceId ?: return
        val taskId = current.taskId ?: return
        if (current.attachmentBusy) return
        if (!acceptsRow(action.attachmentId, action.windowIdentity)) return
        val identity = current.attachmentCatalog.identity
        val token = store.generation.current()
        window.pin(action.attachmentId)
        store.update { copy(attachmentBusy = true, failure = null, retryAction = null) }
        scope.launch {
            if (!ownsOperation(token, identity)) return@launch
            val result = transfers.download(workspaceId, taskId, action.attachmentId)
            if (!ownsOperation(token, identity)) return@launch
            window.pin(null)
            if (!acceptsRow(action.attachmentId, identity)) {
                store.update { copy(attachmentBusy = false) }
                return@launch
            }
            store.update { acceptDownloadResult(result, action) }
        }
    }

    private fun runMutation(
        retryAction: TaskEditorAction.Attachments,
        operation: suspend () -> Outcome<Unit>,
        onSuccess: () -> Unit = {},
    ) {
        if (store.value.attachmentBusy) return
        val token = store.generation.current()
        val identity = store.value.attachmentCatalog.identity
        if (!ownsOperation(token, identity)) return
        store.update { copy(attachmentBusy = true, failure = null, retryAction = null) }
        scope.launch {
            if (!ownsOperation(token, identity)) return@launch
            val result = operation()
            if (!ownsOperation(token, identity)) return@launch
            window.pin(null)
            when (result) {
                is Outcome.Success -> {
                    store.update { copy(attachmentBusy = false, failure = null, retryAction = null) }
                    onSuccess()
                }
                is Outcome.Failure ->
                    store.update {
                        copy(attachmentBusy = false, failure = result.error, retryAction = retryAction)
                    }
            }
        }
    }

    private fun handleTransferUpdate(allTransfers: List<AttachmentTransfer>) {
        val current = store.value
        val filtered = allTransfers.filter { it.workspaceId == current.workspaceId && it.taskId == current.taskId }
        store.update { copy(attachmentTransfers = filtered) }
        val newlyCompleted =
            filtered.any { transfer ->
                transfer.phase == AttachmentTransferPhase.COMPLETED &&
                    observedCompletions.add(transfer.clientUploadId)
            }
        if (newlyCompleted) refresh()
    }

    private fun acceptsRow(
        id: Int,
        identity: Long?,
    ): Boolean =
        window.isCurrent(identity ?: store.value.attachmentCatalog.identity) &&
            !store.value.attachmentCatalog.authorityLost &&
            store.value.attachmentCatalog.items
                .any { it.id == id }

    private fun ownsOperation(
        token: Long,
        identity: Long,
    ) = store.generation.owns(token) && window.isCurrent(identity) && !store.value.attachmentCatalog.authorityLost

    private val observedCompletions = mutableSetOf<String>()
}

private fun TaskAttachmentWindow.handleViewportAction(action: TaskEditorAction.Attachments) {
    when (action) {
        is TaskEditorAction.ContinueAttachments -> more(action.identity, action.preceding)
        is TaskEditorAction.AttachmentViewport -> viewport(action.identity, action.visibleIds)
        else -> Unit
    }
}

private fun TaskEditorUiState.acceptDownloadResult(
    result: Outcome<DownloadedAttachment>,
    action: TaskEditorAction.DownloadAttachment,
) = when (result) {
    is Outcome.Success ->
        copy(
            attachmentBusy = false,
            downloadedAttachment = result.value,
            downloadedAttachmentDisposition = action.disposition,
            failure = null,
            retryAction = null,
        )
    is Outcome.Failure -> copy(attachmentBusy = false, failure = result.error, retryAction = action)
}
