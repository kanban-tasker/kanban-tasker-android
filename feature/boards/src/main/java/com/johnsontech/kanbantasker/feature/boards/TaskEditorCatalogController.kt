package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelection
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnSelectionQuery
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import com.johnsontech.kanbantasker.core.ui.BoardChoicePaging
import com.johnsontech.kanbantasker.core.ui.BoardChoiceViewport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Selected scalar proofs survive discovery eviction, but never an editor ownership change. */
internal class TaskEditorCatalogController(
    private val dependencies: TaskEditorDependencies,
    private val store: TaskEditorStateStore,
    private val location: TaskEditorLocationController,
    private val scope: CoroutineScope,
    private val denied: (AppError) -> Unit,
) {
    private val boards = BoardChoicePaging(dependencies.catalogs.boards, scope)
    private val columns =
        TaskEditorColumnWindow(dependencies.catalogs.columns, scope, { next ->
            store.update { copy(catalogs = catalogs.copy(columns = next)) }
        }, denied)
    private val tags =
        TaskEditorTagWindow(dependencies.catalogs.tags, scope, { next ->
            store.update { copy(catalogs = catalogs.copy(tags = next)) }
        }, denied)
    private val discovery = TaskEditorCatalogDiscovery(store, boards, columns)

    init {
        scope.launch {
            boards.state.collect { next ->
                store.update { copy(catalogs = catalogs.copy(boards = next)) }
                val error = next.error
                if (store.value.catalogs.sheet == TaskEditorCatalogSheet.BOARD && error != null) fail(error)
            }
        }
    }

    fun bind(
        owner: CollectionOwner,
        token: Long,
    ) {
        val current = store.value
        val workspace = current.workspaceId ?: return
        val board = current.boardId ?: return
        if (!store.generation.owns(token)) return
        val binding = current.catalogs.binding + 1
        store.update {
            copy(
                catalogs =
                    catalogs.copy(
                        owner = owner,
                        binding = binding,
                        categoryProof = null,
                        recurrenceProof = null,
                        sheet = null,
                        loading = true,
                        error = null,
                    ),
            )
        }
        boards.close()
        columns.bind(owner, workspace, board)
        tags.bind(owner, workspace)
        proveColumns(binding, token)
    }

    fun clear() {
        boards.close()
        columns.bind(null)
        tags.bind(null)
        store.update { copy(catalogs = TaskEditorCatalogState(binding = catalogs.binding + 1)) }
    }

    fun handle(action: TaskEditorCatalogAction) {
        when (action) {
            is TaskEditorCatalogAction.Open -> open(action.sheet)
            TaskEditorCatalogAction.Close -> store.update { copy(catalogs = catalogs.copy(sheet = null)) }
            is TaskEditorCatalogAction.Search -> discovery.search(action.query)
            is TaskEditorCatalogAction.Continue ->
                discovery.more(action.preceding)
            TaskEditorCatalogAction.Retry -> discovery.retry()
            is TaskEditorCatalogAction.Observe -> discovery.observe(action.viewport)
            is TaskEditorCatalogAction.Pick -> pick(action)
        }
    }

    fun handle(action: TaskEditorTagAction) {
        when (action) {
            TaskEditorTagAction.Open -> {
                openTags()
            }
            TaskEditorTagAction.Close -> store.update { copy(tagSelectorOpen = false) }
            is TaskEditorTagAction.Search -> tags.search(action.query)
            is TaskEditorTagAction.Continue -> tags.more(action.preceding)
            TaskEditorTagAction.Retry -> tags.refresh()
            is TaskEditorTagAction.Observe -> tags.observe(action.viewport)
            is TaskEditorTagAction.Pick -> pickTag(action)
            is TaskEditorTagAction.Remove -> store.removeEditorTag(action)
        }
    }

    private fun open(sheet: TaskEditorCatalogSheet) {
        val current = store.value
        val owner = current.catalogs.owner ?: return
        store.update { copy(catalogs = catalogs.copy(sheet = sheet)) }
        if (sheet == TaskEditorCatalogSheet.BOARD) {
            boards.open(requireNotNull(current.workspaceId), owner)
        } else if (!columns.state.loaded) {
            columns.search("")
        }
    }

    private fun openTags() {
        store.update { copy(tagSelectorOpen = true) }
        if (!tags.state.loaded) tags.search("")
    }

    private fun pick(action: TaskEditorCatalogAction.Pick) {
        val current = store.value
        if (current.catalogs.owner == null || current.catalogs.sheet == null) return
        val intent = store.newCatalogSelectionIntent()
        if (store.isBoardCatalog()) pickBoard(action, intent) else pickColumn(action, intent)
    }

    private fun pickBoard(
        action: TaskEditorCatalogAction.Pick,
        intent: Long,
    ) {
        val id = action.id ?: return
        val current = store.value
        val binding = current.catalogs.binding
        val token = store.generation.current()
        val owner = requireNotNull(current.catalogs.owner)
        store.update { copy(catalogs = catalogs.copy(loading = true)) }
        scope.launch {
            val result = boards.detail(id, action.generation, action.publication)
            if (!store.ownsCatalogSelection(binding, token, intent)) return@launch
            when (result) {
                is Outcome.Success -> location.selectBoard(result.value, owner, token)
                is Outcome.Failure -> fail(result.error)
            }
        }
    }

    private fun pickColumn(
        action: TaskEditorCatalogAction.Pick,
        intent: Long,
    ) {
        val current = store.value
        val binding = current.catalogs.binding
        val token = store.generation.current()
        val owner = requireNotNull(current.catalogs.owner)
        val recurrence = current.catalogs.sheet == TaskEditorCatalogSheet.RECURRENCE
        if (action.id == null && recurrence) {
            store.update { copy(recurrenceTargetColumn = null, catalogs = catalogs.copy(recurrenceProof = null, sheet = null)) }
            return
        }
        val id = action.id ?: return
        if (!columns.admits(action.generation, action.publication, id)) return
        val selected = columns.state.items.first { it.id == id }
        scope.launch {
            val proof =
                dependencies.catalogs.columns.selection(
                    requireNotNull(current.workspaceId),
                    requireNotNull(current.boardId),
                    ConfiguredColumnSelectionQuery(columnId = id),
                    owner,
                )
            if (!store.ownsCatalogSelection(binding, token, intent) ||
                !columns.admits(action.generation, action.publication, id)
            ) {
                return@launch
            }
            when (proof) {
                is Outcome.Success -> store.applyColumnProof(selected, proof.value, recurrence)
                is Outcome.Failure -> fail(proof.error)
            }
        }
    }

    private fun pickTag(action: TaskEditorTagAction.Pick) {
        if (!tags.admits(action.generation, action.publication, action.id)) return
        val tag = tags.state.items.first { it.id == action.id }
        store.update { copy(selectedTagNames = TaskEditorTagSelectionPolicy.toggle(selectedTagNames, tag.name)) }
    }

    private fun proveColumns(
        binding: Long,
        token: Long,
    ) {
        val current = store.value
        val owner = current.catalogs.owner ?: return
        val workspace = requireNotNull(current.workspaceId)
        val board = requireNotNull(current.boardId)
        scope.launch {
            val category =
                dependencies.catalogs.columns.selection(
                    workspace,
                    board,
                    ConfiguredColumnSelectionQuery(name = current.category.takeIf(String::isNotBlank)),
                    owner,
                )
            if (!store.ownsCatalogSelection(binding, token, current.catalogs.selectionIntent)) return@launch
            when (category) {
                is Outcome.Failure -> fail(category.error)
                is Outcome.Success -> {
                    store.update {
                        val selected = category.value.selected
                        val default = selected ?: category.value.firstConfiguredColumn
                        val canonical = selected?.columnName ?: this.category
                        copy(
                            category = if (this.category.isBlank()) default?.columnName.orEmpty() else canonical,
                            catalogs =
                                catalogs.copy(
                                    categoryProof = category.value.copy(selected = if (this.category.isBlank()) default else selected),
                                    loading = false,
                                ),
                        )
                    }
                    proveRecurrence(current.recurrenceTargetColumn, binding, token)
                }
            }
        }
    }

    private suspend fun proveRecurrence(
        name: String?,
        binding: Long,
        token: Long,
    ) {
        if (name == null) return
        val current = store.value
        val result =
            dependencies.catalogs.columns.selection(
                requireNotNull(current.workspaceId),
                requireNotNull(current.boardId),
                ConfiguredColumnSelectionQuery(name = name),
                requireNotNull(current.catalogs.owner),
            )
        if (!store.ownsCatalog(binding, token) || store.value.recurrenceTargetColumn != name) return
        when (result) {
            is Outcome.Success -> store.update { copy(catalogs = catalogs.copy(recurrenceProof = result.value)) }
            is Outcome.Failure -> fail(result.error)
        }
    }

    private fun fail(error: AppError) {
        if (error is AppError.Authentication || error is AppError.Access || error is AppError.FeatureDenied) {
            denied(error)
        } else {
            store.update { copy(catalogs = catalogs.copy(loading = false, error = error)) }
        }
    }
}

private fun TaskEditorStateStore.isBoardCatalog() = value.catalogs.sheet == TaskEditorCatalogSheet.BOARD

private fun TaskEditorStateStore.removeEditorTag(action: TaskEditorTagAction.Remove) {
    if (action.binding != value.catalogs.binding) return
    update { copy(selectedTagNames = TaskEditorTagSelectionPolicy.remove(selectedTagNames, action.name)) }
}

private fun TaskEditorStateStore.newCatalogSelectionIntent(): Long {
    val intent = value.catalogs.selectionIntent + 1
    update { copy(catalogs = catalogs.copy(selectionIntent = intent)) }
    return intent
}

private fun TaskEditorStateStore.applyColumnProof(
    column: KanbanColumn,
    proof: ConfiguredColumnSelection,
    recurrence: Boolean,
) {
    update {
        if (recurrence) {
            copy(
                recurrenceTargetColumn = column.columnName,
                catalogs = catalogs.copy(recurrenceProof = proof, sheet = null, loading = false),
            )
        } else {
            copy(category = column.columnName, catalogs = catalogs.copy(categoryProof = proof, sheet = null, loading = false))
        }
    }
}

private fun TaskEditorStateStore.ownsCatalog(
    binding: Long,
    token: Long,
) = generation.owns(token) && value.catalogs.binding == binding

private fun TaskEditorStateStore.ownsCatalogSelection(
    binding: Long,
    token: Long,
    intent: Long,
) = ownsCatalog(binding, token) && value.catalogs.selectionIntent == intent

private class TaskEditorCatalogDiscovery(
    private val store: TaskEditorStateStore,
    private val boards: BoardChoicePaging,
    private val columns: TaskEditorColumnWindow,
) {
    fun search(query: String) {
        if (store.isBoardCatalog()) boards.search(query) else columns.search(query)
    }

    fun more(preceding: Boolean) {
        if (!store.isBoardCatalog()) {
            columns.more(preceding)
        } else if (preceding) {
            boards.loadEarlier()
        } else {
            boards.loadMore()
        }
    }

    fun retry() {
        if (store.isBoardCatalog()) boards.retry() else columns.refresh()
    }

    fun observe(viewport: EditorCatalogViewport) {
        if (store.isBoardCatalog()) {
            boards.observe(BoardChoiceViewport(viewport.id, viewport.offset, viewport.generation, viewport.publication))
        } else {
            columns.observe(viewport)
        }
    }
}
