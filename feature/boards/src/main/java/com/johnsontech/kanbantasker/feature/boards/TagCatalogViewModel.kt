package com.johnsontech.kanbantasker.feature.boards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.domain.TagRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.RgbHexColor
import com.johnsontech.kanbantasker.core.model.TaskTag
import com.johnsontech.kanbantasker.core.model.TaskTagDraft
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TagCatalogUiState(
    val workspaceId: Int? = null,
    val tags: List<TaskTag> = emptyList(),
    val loading: Boolean = false,
    val mutating: Boolean = false,
    val editor: TaskTagDraft? = null,
    val deleteCandidate: TaskTag? = null,
    val error: AppError? = null,
    val window: TagCatalogWindowState = TagCatalogWindowState(),
) {
    val canSave: Boolean
        get() = editor?.let { it.name.isNotBlank() && RgbHexColor.normalize(it.colorHex) != null } == true && !mutating
}

sealed interface TagCatalogAction {
    sealed interface Catalog : TagCatalogAction

    sealed interface Window : Catalog

    sealed interface Editor : TagCatalogAction

    sealed interface Deletion : TagCatalogAction

    data object Refresh : Window

    data class Search(
        val query: String,
    ) : Window

    data class Viewport(
        val tagId: Int,
    ) : Window

    data class Continue(
        val preceding: Boolean,
    ) : Window

    data object BeginCreate : Catalog

    data class BeginEdit(
        val tag: TaskTag,
    ) : Catalog

    data class RequestDelete(
        val tag: TaskTag,
    ) : Catalog

    data object ClearError : Catalog

    data class ChangeName(
        val value: String,
    ) : Editor

    data class ChangeColor(
        val value: String,
    ) : Editor

    data object Save : Editor

    data object DismissEditor : Editor

    data object ConfirmDelete : Deletion

    data object DismissDelete : Deletion
}

@HiltViewModel
class TagCatalogViewModel
    @Inject
    constructor(
        private val repository: TagRepository,
        catalogRepository: TagCatalogRepository,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(TagCatalogUiState())
        private val generation = GenerationGuard()
        private val catalog = TagCatalogWindow(catalogRepository, viewModelScope, ::onAuthorityChanged)
        val state: StateFlow<TagCatalogUiState> = mutableState.asStateFlow()

        init {
            viewModelScope.launch {
                catalog.state.collect { page ->
                    update {
                        copy(
                            tags = page.items,
                            loading = page.loading && page.items.isEmpty(),
                            window = page,
                            error = if (!mutating && editor == null && deleteCandidate == null) page.error else error,
                        )
                    }
                }
            }
        }

        fun open(workspaceId: Int) {
            if (mutableState.value.workspaceId == workspaceId) {
                catalog.open(workspaceId)
                return
            }
            generation.advance()
            mutableState.value = TagCatalogUiState(workspaceId = workspaceId, loading = true)
            catalog.open(workspaceId)
        }

        fun onAction(action: TagCatalogAction) {
            when (action) {
                is TagCatalogAction.Catalog -> onCatalogAction(action)
                is TagCatalogAction.Editor -> onEditorAction(action)
                is TagCatalogAction.Deletion -> onDeletionAction(action)
            }
        }

        private fun onCatalogAction(action: TagCatalogAction.Catalog) {
            if (mutableState.value.mutating && action !is TagCatalogAction.Viewport) return
            when (action) {
                is TagCatalogAction.Window -> onWindowAction(action)
                TagCatalogAction.BeginCreate ->
                    update {
                        copy(editor = TaskTagDraft(name = "", colorHex = DEFAULT_TAG_COLOR), error = null)
                    }
                is TagCatalogAction.BeginEdit ->
                    update {
                        copy(
                            editor = TaskTagDraft(action.tag.id, action.tag.name, action.tag.colorHex),
                            error = null,
                        )
                    }
                is TagCatalogAction.RequestDelete -> update { copy(deleteCandidate = action.tag, error = null) }
                TagCatalogAction.ClearError -> update { copy(error = null) }
            }
        }

        private fun onEditorAction(action: TagCatalogAction.Editor) {
            when (action) {
                is TagCatalogAction.ChangeName -> update { copy(editor = editor?.copy(name = action.value)) }
                is TagCatalogAction.ChangeColor -> update { copy(editor = editor?.copy(colorHex = action.value)) }
                TagCatalogAction.Save -> save()
                TagCatalogAction.DismissEditor -> update { copy(editor = null) }
            }
        }

        private fun onDeletionAction(action: TagCatalogAction.Deletion) {
            when (action) {
                TagCatalogAction.ConfirmDelete -> delete()
                TagCatalogAction.DismissDelete -> update { copy(deleteCandidate = null) }
            }
        }

        private fun onWindowAction(action: TagCatalogAction.Window) {
            when (action) {
                TagCatalogAction.Refresh -> catalog.refresh()
                is TagCatalogAction.Search -> catalog.search(action.query)
                is TagCatalogAction.Viewport -> catalog.rememberViewport(action.tagId)
                is TagCatalogAction.Continue -> catalog.more(action.preceding)
            }
        }

        private fun save() {
            val current = mutableState.value
            val workspaceId = current.workspaceId ?: return
            val submittedDraft = current.submittedDraft() ?: return
            val token = generation.beginTagMutation(catalog)
            val owner = catalog.owner ?: return
            update { copy(mutating = true, error = null) }
            viewModelScope.launch {
                if (!ownsMutation(token, owner)) return@launch
                when (val result = repository.save(workspaceId, submittedDraft)) {
                    is Outcome.Success -> {
                        finishMutation(token) { copy(editor = null) }
                    }
                    is Outcome.Failure -> if (generation.owns(token)) fail(result.error)
                }
            }
        }

        private fun delete() {
            val current = mutableState.value
            if (current.mutating) return
            val workspaceId = current.workspaceId ?: return
            val tag = current.deleteCandidate ?: return
            val token = generation.beginTagMutation(catalog)
            val owner = catalog.owner ?: return
            update { copy(mutating = true, error = null) }
            viewModelScope.launch {
                if (!ownsMutation(token, owner)) return@launch
                when (val result = repository.delete(workspaceId, tag.id, removeFromTasks = true)) {
                    is Outcome.Success -> {
                        finishMutation(token) { copy(deleteCandidate = null) }
                    }
                    is Outcome.Failure -> if (generation.owns(token)) fail(result.error)
                }
            }
        }

        private fun finishMutation(
            token: Long,
            finishMutation: TagCatalogUiState.() -> TagCatalogUiState,
        ) {
            if (!generation.owns(token)) return
            update { copy(mutating = false, error = null).finishMutation() }
            catalog.refresh()
        }

        private fun fail(error: AppError) =
            update {
                copy(loading = false, mutating = false, error = error)
            }

        private fun ownsMutation(
            token: Long,
            owner: CollectionOwner,
        ) = generation.owns(token) && catalog.owner == owner

        private fun onAuthorityChanged() {
            generation.advance()
            update { copy(tags = emptyList(), editor = null, deleteCandidate = null, mutating = false, error = null) }
        }

        private fun update(transform: TagCatalogUiState.() -> TagCatalogUiState) {
            mutableState.value = mutableState.value.transform()
        }
    }

internal fun String.isValidTagColor(): Boolean = RgbHexColor.normalize(this) != null

private fun TagCatalogUiState.submittedDraft(): TaskTagDraft? {
    if (!canSave) return null
    val draft = editor ?: return null
    return draft.copy(name = draft.name.trim(), colorHex = requireNotNull(RgbHexColor.normalize(draft.colorHex)))
}

private fun GenerationGuard.beginTagMutation(catalog: TagCatalogWindow): Long {
    catalog.invalidate()
    return advance()
}

private const val DEFAULT_TAG_COLOR = "#0C66E4"
