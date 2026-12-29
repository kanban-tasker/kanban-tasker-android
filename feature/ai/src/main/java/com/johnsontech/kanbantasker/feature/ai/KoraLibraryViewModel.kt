package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface KoraLibraryDeleteTarget {
    data class Conversation(
        val id: Long,
        val title: String,
    ) : KoraLibraryDeleteTarget

    data object All : KoraLibraryDeleteTarget
}

data class KoraLibraryUiState(
    val regionalAvailability: AiAvailability? = null,
    val workspaceId: Int? = null,
    val conversations: List<AiConversationSummary> = emptyList(),
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val deleting: Boolean = false,
    val pendingDelete: KoraLibraryDeleteTarget? = null,
    val error: AppError? = null,
    val nextCursor: String? = null,
    val totalCount: Int? = null,
    val refreshRequired: Boolean = false,
    val continuationPaused: Boolean = false,
    val readerGeneration: Long = 0,
    val hasNewer: Boolean = false,
    val collectionVersion: String? = null,
    val publication: Long = 0,
    val viewport: KoraHistoryViewport? = null,
)

@HiltViewModel
class KoraLibraryViewModel
    @Inject
    constructor(
        private val repository: AiRepository,
        workspaces: WorkspaceRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(KoraLibraryUiState())
        private val workspaceGeneration = GenerationGuard()
        private val availabilityGeneration = GenerationGuard()
        private var pageJob: Job? = null
        private var owner: CollectionOwner? = null
        private val paging = KoraLibraryPaging(repository, { mutableState.value }, { mutableState.value = it })
        val state: StateFlow<KoraLibraryUiState> = mutableState.asStateFlow()

        init {
            viewModelScope.launch {
                combine(workspaces.selectedWorkspaceId, repository.collectionOwner, ::Pair).collect { (workspaceId, authority) ->
                    selectWorkspace(workspaceId, authority)
                }
            }
        }

        fun refreshAvailability() {
            val token = availabilityGeneration.advance()
            mutableState.value = mutableState.value.copy(regionalAvailability = null)
            viewModelScope.launch {
                val result = repository.availability()
                if (availabilityGeneration.owns(token)) {
                    mutableState.value = mutableState.value.copy(regionalAvailability = result)
                }
            }
        }

        fun refresh() {
            val workspaceId = mutableState.value.workspaceId ?: return
            if (owner == null) return
            pageJob?.cancel()
            val generation = workspaceGeneration.advance()
            mutableState.value =
                mutableState.value.copy(
                    refreshing = true,
                    refreshRequired = false,
                    nextCursor = null,
                    error = null,
                    continuationPaused = false,
                    readerGeneration = generation,
                )
            val initiatingOwner = owner
            pageJob = viewModelScope.launch { paging.load(workspaceId, null, initiatingOwner) { owns(workspaceId, generation) } }
        }

        fun loadMore() {
            val current = mutableState.value
            val workspaceId = current.workspaceId ?: return
            val cursor = current.nextCursor ?: return
            if (current.refreshing || current.refreshRequired || current.deleting) return
            if (current.error != null || current.continuationPaused) return
            val generation = workspaceGeneration.current()
            mutableState.value = current.copy(refreshing = true, error = null)
            val initiatingOwner = owner
            pageJob = viewModelScope.launch { paging.load(workspaceId, cursor, initiatingOwner) { owns(workspaceId, generation) } }
        }

        fun loadNewer() {
            val current = mutableState.value
            val workspaceId = current.workspaceId ?: return
            if (!current.hasNewer || !libraryContinuationReady(current)) return
            val generation = workspaceGeneration.current()
            val initiatingOwner = owner
            mutableState.value = current.copy(refreshing = true)
            pageJob = viewModelScope.launch { paging.newer(workspaceId, { owns(workspaceId, generation) }, initiatingOwner) }
        }

        fun observeViewport(viewport: KoraHistoryViewport) {
            if (viewport.generation == mutableState.value.readerGeneration) paging.observe(viewport)
        }

        fun refreshOnResume() {
            val current = mutableState.value
            if (!current.loading && !current.refreshing && !current.deleting) refresh()
        }

        private val mutations =
            KoraLibraryMutations(
                repository,
                paging,
                mutableState,
                KoraLibraryMutationContext(
                    viewModelScope,
                    workspaceGeneration,
                    { owner },
                    ::refresh,
                    ::canUseWindow,
                    ::canUseRow,
                ),
            )
        val requestDelete = mutations::requestDelete
        val requestDeleteAll = mutations::requestDeleteAll
        val dismissDelete = mutations::dismissDelete
        val confirmDelete = mutations::confirmDelete

        fun canUseWindow(rendered: KoraLibraryUiState): Boolean {
            val current = mutableState.value
            return owner != null && sameLibraryWindow(current, rendered) && libraryReadReady(current)
        }

        fun canUseRow(
            rendered: KoraLibraryUiState,
            id: Long,
        ): Boolean = canUseWindow(rendered) && mutableState.value.conversations.any { it.id == id }

        fun canUseDelete(rendered: KoraLibraryUiState): Boolean =
            canUseWindow(rendered) && rendered.pendingDelete != null && mutableState.value.pendingDelete == rendered.pendingDelete

        fun openOwned(
            rendered: KoraLibraryUiState,
            id: Long,
            open: (Long) -> Unit,
        ) {
            val initiatingOwner = owner ?: return
            if (!canUseRow(rendered, id)) return
            viewModelScope.launch {
                if (repository.collectionOwner.first() == initiatingOwner && canUseRow(rendered, id)) open(id)
            }
        }

        fun dismissError() {
            mutableState.value = mutableState.value.copy(error = null)
        }

        private fun selectWorkspace(
            workspaceId: Int?,
            authority: CollectionOwner?,
        ) {
            if (mutableState.value.workspaceId == workspaceId && owner == authority) return
            workspaceGeneration.advance()
            pageJob?.cancel()
            owner = authority
            paging.reset()
            mutableState.value = KoraLibraryUiState(workspaceId = workspaceId, loading = workspaceId != null && authority != null)
            if (workspaceId != null && authority != null) refresh()
        }

        private fun owns(
            workspaceId: Int,
            generation: Long,
        ): Boolean = mutableState.value.workspaceId == workspaceId && workspaceGeneration.owns(generation)
    }

private fun sameLibraryWindow(
    current: KoraLibraryUiState,
    rendered: KoraLibraryUiState,
): Boolean =
    current.workspaceId == rendered.workspaceId &&
        current.readerGeneration == rendered.readerGeneration &&
        current.publication == rendered.publication &&
        current.collectionVersion == rendered.collectionVersion &&
        current.collectionVersion != null

private fun libraryReadReady(state: KoraLibraryUiState): Boolean {
    val reading = state.refreshing || state.loading
    val blocked = state.refreshRequired || state.deleting
    return !reading && !blocked
}

private fun libraryContinuationReady(state: KoraLibraryUiState): Boolean {
    val blocked = state.refreshing || state.deleting
    return !blocked && state.error == null
}
