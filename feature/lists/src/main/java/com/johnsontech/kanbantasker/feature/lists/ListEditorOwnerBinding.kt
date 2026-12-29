package com.johnsontech.kanbantasker.feature.lists

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ListEditorOwnerBinding(
    reader: ListReadRepository,
    private val state: MutableStateFlow<ListsUiState>,
    private val saved: SavedStateHandle,
    scope: CoroutineScope,
) {
    var owner: CollectionOwner? = null
        private set

    init {
        scope.launch { reader.collectionOwner.collect(::bind) }
    }

    private fun bind(next: CollectionOwner?) {
        if (owner == next) return
        val previous = owner
        owner = next
        if (next == null) {
            if (previous != null) clear()
            state.update { it.copy(listEditor = null, itemEditor = null, editorLoading = false) }
            return
        }
        val identity = "${next.environment}:${next.accountId}"
        if (saved.get<String>(OWNER_KEY) != identity) clear()
        saved[OWNER_KEY] = identity
        restore()
    }

    fun restore() {
        val current = owner ?: return
        val workspace = state.value.workspaceId ?: return
        state.update {
            it.copy(
                listEditor =
                    (it.listEditor ?: restoreListEditor(saved))
                        ?.takeIf { editor -> editor.workspaceId == workspace }
                        ?.let { editor -> editor.copy(owner = current, submitting = editor.submitting && editor.owner == current) },
                itemEditor =
                    (it.itemEditor ?: restoreItemEditor(saved))
                        ?.takeIf { editor -> editor.workspaceId == workspace }
                        ?.let { editor -> editor.copy(owner = current, submitting = editor.submitting && editor.owner == current) },
                editorLoading = false,
            )
        }
    }

    private fun clear() {
        persistListEditor(null, saved)
        persistItemEditor(null, saved)
        saved.remove<String>(OWNER_KEY)
        state.update { it.copy(listEditor = null, itemEditor = null, editorLoading = false) }
    }
}

private const val OWNER_KEY = "lists_editor_owner"
