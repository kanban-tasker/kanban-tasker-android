package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.model.TaskListItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class TaskEditorListCopyWriter(
    private val reader: ListReadRepository,
    private val writer: BoardRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
    private val currentBinding: () -> ListCopyBinding?,
) {
    private var copying = false
    private var uncertain: ListCopyIntent? = null
    var acceptedCopy: TaskEditorListCopyReceipt? = null
        private set

    fun publishAdmission() {
        val acknowledgedScope = uncertain?.binding?.sameTaskAccount(currentBinding()) == true
        store.update {
            copy(listCopy = listCopy.copy(copying = copying, unconfirmedCopy = uncertain != null, canAcknowledgeCopy = acknowledgedScope))
        }
    }

    fun acknowledge(window: Long) {
        val owned = currentBinding() ?: return
        scope.launch {
            if (!owns(owned, window)) return@launch
            if (uncertain?.binding?.sameTaskAccount(owned) != true) return@launch
            uncertain = null
            store.update { copy(listCopy = listCopy.copy(error = null)) }
            publishAdmission()
        }
    }

    fun copyTo(
        binding: ListCopyBinding?,
        window: Long,
        listId: Int,
    ) {
        val owned = binding ?: return
        val list =
            store.value.listCopy.items
                .firstOrNull { it.id == listId } ?: return
        if (!canCopy(store.value)) return
        val intent = ListCopyIntent(owned, list.id, list.name)
        copying = true
        store.update { copy(lifecycleBusy = true, operationMessage = null, listCopy = listCopy.copy(error = null)) }
        publishAdmission()
        scope.launch { dispatch(intent, window) }
    }

    private fun canCopy(state: TaskEditorUiState): Boolean = state.canCopyListDestination && !copying && uncertain == null

    private suspend fun dispatch(
        intent: ListCopyIntent,
        window: Long,
    ) {
        var dispatched = false
        var acknowledged = false
        try {
            if (!owns(intent.binding, window)) return
            dispatched = true
            val result = writer.copyTaskToList(intent.binding.workspaceId, intent.listId, intent.binding.taskId)
            if (result is Outcome.Success) {
                acceptedCopy = TaskEditorListCopyReceipt(intent.binding, intent.listId, result.value)
                acknowledged = true
            }
            publishResult(intent, result)
        } catch (cancelled: CancellationException) {
            if (dispatched && !acknowledged) uncertain = intent
            throw cancelled
        } finally {
            copying = false
            if (ownsPresentation(intent.binding)) store.update { copy(lifecycleBusy = false) }
            publishAdmission()
        }
    }

    private suspend fun publishResult(
        intent: ListCopyIntent,
        result: Outcome<TaskListItem>,
    ) {
        when (result) {
            is Outcome.Success -> Unit
            is Outcome.Failure -> if (copyMayHaveCommitted(result.error)) uncertain = intent
        }
        val owner = reader.collectionOwner.first()
        if (owner != intent.binding.owner || !ownsPresentation(intent.binding)) return
        when (result) {
            is Outcome.Success -> store.update { copy(operationMessage = "Copied to ${intent.listName}.") }
            is Outcome.Failure -> publishFailure(result.error)
        }
    }

    private fun publishFailure(error: AppError) {
        val denied = error is AppError.Authentication || error is AppError.Access || error is AppError.FeatureDenied
        store.update {
            val next =
                if (denied) {
                    listCopy.copy(
                        items = emptyList(),
                        totalCount = null,
                        hasMore = false,
                        requiresRefresh = true,
                    )
                } else {
                    listCopy
                }
            copy(listCopy = next.copy(error = if (uncertain == null) error else null))
        }
    }

    private suspend fun owns(
        owned: ListCopyBinding,
        window: Long,
    ): Boolean {
        val owner = reader.collectionOwner.first()
        return owner == owned.owner && ownsPresentation(owned) && store.value.listCopy.window == window && store.value.listCopy.visible
    }

    private fun ownsPresentation(owned: ListCopyBinding): Boolean =
        currentBinding() == owned &&
            store.generation.owns(owned.presentation) &&
            store.value.workspaceId == owned.workspaceId &&
            store.value.taskId == owned.taskId
}

internal data class TaskEditorListCopyReceipt(
    val binding: ListCopyBinding,
    val listId: Int,
    val item: TaskListItem,
)

private data class ListCopyIntent(
    val binding: ListCopyBinding,
    val listId: Int,
    val listName: String,
)

private fun ListCopyBinding.sameTaskAccount(other: ListCopyBinding?): Boolean {
    if (other == null) return false
    return owner.environment == other.owner.environment &&
        owner.accountId == other.owner.accountId &&
        workspaceId == other.workspaceId &&
        taskId == other.taskId
}

private fun copyMayHaveCommitted(error: AppError): Boolean =
    when (error) {
        is AppError.Network, is AppError.Unexpected, is AppError.Storage, is AppError.Authentication, is AppError.Access -> true
        else -> false
    }
