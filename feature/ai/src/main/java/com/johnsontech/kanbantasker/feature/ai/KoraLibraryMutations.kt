package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal data class KoraLibraryMutationContext(
    val scope: CoroutineScope,
    val generation: GenerationGuard,
    val owner: () -> CollectionOwner?,
    val refresh: () -> Unit,
    val admitWindow: (KoraLibraryUiState) -> Boolean,
    val admitRow: (KoraLibraryUiState, Long) -> Boolean,
)

internal class KoraLibraryMutations(
    private val repository: AiRepository,
    private val paging: KoraLibraryPaging,
    private val state: MutableStateFlow<KoraLibraryUiState>,
    private val context: KoraLibraryMutationContext,
) {
    fun requestDelete(conversation: AiConversationSummary) {
        val current = state.value
        if (conversation.workspaceId == current.workspaceId && context.admitRow(current, conversation.id)) {
            state.value = current.copy(pendingDelete = KoraLibraryDeleteTarget.Conversation(conversation.id, conversation.title))
        }
    }

    fun requestDeleteAll() {
        if (context.admitWindow(state.value) && state.value.conversations.isNotEmpty()) {
            state.value = state.value.copy(pendingDelete = KoraLibraryDeleteTarget.All)
        }
    }

    fun dismissDelete() {
        if (!state.value.deleting) state.value = state.value.copy(pendingDelete = null)
    }

    fun confirmDelete() {
        val workspaceId = state.value.workspaceId ?: return
        val target = state.value.pendingDelete ?: return
        if (state.value.deleting || state.value.refreshing || state.value.refreshRequired) return
        val generation = context.generation.current()
        val owner = context.owner() ?: return
        state.value = state.value.copy(deleting = true, error = null)
        context.scope.launch { performDelete(workspaceId, generation, target, owner) }
    }

    private suspend fun performDelete(
        workspaceId: Int,
        generation: Long,
        target: KoraLibraryDeleteTarget,
        owner: CollectionOwner,
    ) {
        if (!ownsOriginal(workspaceId, generation, owner) || state.value.pendingDelete != target) return
        val result = deleteTarget(workspaceId, target)
        if (!ownsOriginal(workspaceId, generation, owner)) return
        when (result) {
            is Outcome.Success -> acknowledgeDelete(target)
            is Outcome.Failure -> state.value = state.value.copy(deleting = false, error = result.error)
        }
    }

    private suspend fun ownsOriginal(
        workspaceId: Int,
        generation: Long,
        owner: CollectionOwner,
    ): Boolean {
        val currentOwner = repository.collectionOwner.first()
        return currentOwner == owner && context.generation.owns(generation) && state.value.workspaceId == workspaceId
    }

    private suspend fun deleteTarget(
        workspaceId: Int,
        target: KoraLibraryDeleteTarget,
    ): Outcome<Unit> =
        when (target) {
            is KoraLibraryDeleteTarget.Conversation -> repository.delete(workspaceId, target.id)
            KoraLibraryDeleteTarget.All -> repository.deleteAll()
        }

    private fun acknowledgeDelete(target: KoraLibraryDeleteTarget) {
        when (target) {
            is KoraLibraryDeleteTarget.Conversation -> paging.acknowledgeDeleted(target.id)
            KoraLibraryDeleteTarget.All -> {
                paging.reset()
                state.value = state.value.copy(conversations = emptyList(), totalCount = 0, hasNewer = false)
            }
        }
        state.value = state.value.copy(deleting = false, pendingDelete = null, nextCursor = null)
        if (target is KoraLibraryDeleteTarget.Conversation) context.refresh()
    }
}
