package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListWriteRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal sealed interface ListPageMutation {
    data object ArchiveList : ListPageMutation

    data class ArchiveItem(
        val itemId: Int,
    ) : ListPageMutation

    data class CompleteItem(
        val itemId: Int,
        val completed: Boolean,
    ) : ListPageMutation
}

data class ListPageMutationState(
    val busy: Boolean = false,
    val error: AppError? = null,
    val archivedListVersion: Long = 0,
)

/** Commands retain the rendered page's authority and never automatically replay a mutation. */
internal class ListPagedMutations(
    private val writes: ListWriteRepository,
    private val pages: ListsPagingController,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(ListPageMutationState())
    val state = mutableState.asStateFlow()
    private var generation = 0L

    init {
        scope.launch {
            pages.state.map { it.session }.distinctUntilChanged().collect {
                generation++
                mutableState.value = state.value.copy(busy = false, error = null)
            }
        }
    }

    fun submit(
        target: ListPageTarget,
        mutation: ListPageMutation,
    ) {
        if (state.value.busy || !eligible(target, mutation)) return
        val token = ++generation
        mutableState.value = state.value.copy(busy = true, error = null)
        scope.launch {
            if (!owns(target, token)) return@launch
            val result = execute(target, mutation)
            if (!owns(target, token)) return@launch
            when (result) {
                is Outcome.Success -> complete(mutation)
                is Outcome.Failure -> mutableState.value = state.value.copy(busy = false, error = result.error)
            }
        }
    }

    fun clearError() {
        mutableState.value = state.value.copy(error = null)
    }

    private fun owns(
        target: ListPageTarget,
        token: Long,
    ) = token == generation && pages.owns(target.session)

    private fun eligible(
        target: ListPageTarget,
        mutation: ListPageMutation,
    ): Boolean {
        if (!pages.owns(target.session) ||
            pages.state.value.catalog.items
                .none { it.id == target.listId }
        ) {
            return false
        }
        val itemId =
            when (mutation) {
                ListPageMutation.ArchiveList -> return true
                is ListPageMutation.ArchiveItem -> mutation.itemId
                is ListPageMutation.CompleteItem -> mutation.itemId
            }
        val window = pages.state.value.windows[target.listId] ?: return false
        return window.items?.items?.any { it.id == itemId } == true ||
            window.groupItems.values.any { group -> group.items.any { it.id == itemId } }
    }

    private suspend fun execute(
        target: ListPageTarget,
        mutation: ListPageMutation,
    ): Outcome<*> {
        val owner = target.session.owner
        val workspace = target.session.workspaceId
        return when (mutation) {
            ListPageMutation.ArchiveList -> writes.archiveList(owner, workspace, target.listId)
            is ListPageMutation.ArchiveItem -> writes.archiveItem(owner, workspace, target.listId, mutation.itemId)
            is ListPageMutation.CompleteItem -> writes.setCompleted(owner, workspace, target.listId, mutation.itemId, mutation.completed)
        }
    }

    private fun complete(mutation: ListPageMutation) {
        mutableState.value =
            state.value.copy(
                busy = false,
                archivedListVersion = state.value.archivedListVersion + if (mutation == ListPageMutation.ArchiveList) 1 else 0,
            )
        pages.refresh()
    }
}
