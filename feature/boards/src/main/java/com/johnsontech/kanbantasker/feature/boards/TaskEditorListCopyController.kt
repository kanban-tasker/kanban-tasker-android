package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.ListReadRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListCatalogPage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal class TaskEditorListCopyController(
    private val reader: ListReadRepository,
    private val writer: BoardRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
) {
    private var binding: ListCopyBinding? = null
    private var generation = 0L
    private var readJob: Job? = null
    private var cursor: String? = null
    private var revision: String? = null
    private var pages = 0
    private var readAnchor: Int? = null
    private val cursors = mutableSetOf<String>()
    private val copies = TaskEditorListCopyWriter(reader, writer, store, scope) { binding }

    // A known receipt belongs to its original editor, even if that presentation has closed.
    val acceptedCopy get() = copies.acceptedCopy

    init {
        scope.launch {
            reader.collectionOwner.collect { next ->
                if (binding?.owner != null && binding?.owner != next) clear()
            }
        }
    }

    fun bind(
        owner: CollectionOwner,
        presentation: Long,
    ) {
        clear()
        val state = store.value
        val workspace = state.workspaceId ?: return
        val task = state.taskId ?: return
        binding = ListCopyBinding(owner, presentation, workspace, task)
        copies.publishAdmission()
    }

    fun clear() {
        readJob?.cancel()
        binding = null
        generation++
        cursor = null
        revision = null
        cursors.clear()
        pages = 0
        readAnchor = null
        store.update { copy(listCopy = TaskEditorListCopyState(window = generation)) }
        copies.publishAdmission()
    }

    fun handle(action: TaskEditorListCopyAction) {
        if (action.window != generation) return
        if (action is TaskEditorListCopyAction.Open) {
            if (binding != null) reset("", null)
            return
        }
        if (store.value.listCopy.visible) handleVisible(action)
    }

    private fun handleVisible(action: TaskEditorListCopyAction) {
        when (action) {
            is TaskEditorListCopyAction.Search -> reset(action.query, null)
            is TaskEditorListCopyAction.More -> more()
            is TaskEditorListCopyAction.Start -> reset(store.value.listCopy.query, null)
            is TaskEditorListCopyAction.Refresh -> {
                reset(
                    store.value.listCopy.query,
                    store.value.listCopy.items
                        .firstOrNull()
                        ?.id,
                    preserveRows = true,
                )
            }
            is TaskEditorListCopyAction.Close -> hide()
            is TaskEditorListCopyAction.Copy -> copies.copyTo(binding, action.window, action.listId)
            is TaskEditorListCopyAction.AcknowledgeDestinationChecked -> copies.acknowledge(action.window)
            is TaskEditorListCopyAction.Open -> Unit
        }
    }

    private fun hide() {
        readJob?.cancel()
        generation++
        store.update { copy(listCopy = TaskEditorListCopyState(window = generation)) }
        copies.publishAdmission()
    }

    private fun reset(
        query: String,
        anchor: Int?,
        preserveRows: Boolean = false,
    ) {
        readJob?.cancel()
        generation++
        cursor = null
        revision = null
        cursors.clear()
        pages = 0
        readAnchor = anchor
        store.update {
            val next = if (preserveRows) listCopy else TaskEditorListCopyState()
            copy(listCopy = next.copy(visible = true, window = generation, query = query, requiresRefresh = false))
        }
        copies.publishAdmission()
        if (query.trim().length > MAX_QUERY) {
            fail(AppError.Validation("Use at most $MAX_QUERY characters to search lists."), true)
        } else {
            read(null, anchor)
        }
    }

    private fun more() {
        val state = store.value.listCopy
        val next = cursor ?: return
        if (state.loading || state.requiresRefresh) return
        val replaceWindow = state.windowFull
        if (replaceWindow) {
            generation++
            pages = 0
            cursors.clear()
            store.update { copy(listCopy = listCopy.copy(window = generation)) }
        }
        read(next, readAnchor, replaceWindow)
    }

    private fun read(
        next: String?,
        anchor: Int?,
        replaceWindow: Boolean = false,
    ) {
        val owned = binding ?: return
        val window = generation
        val query = store.value.listCopy.query
        store.update { copy(listCopy = listCopy.copy(loading = true, error = null)) }
        readJob =
            scope.launch {
                if (!owns(owned, window)) return@launch
                val result = reader.lists(owned.owner, owned.workspaceId, query, next, anchor, includeArchived = true)
                if (!owns(owned, window)) return@launch
                when (result) {
                    is Outcome.Success -> accept(result.value, next, anchor, replaceWindow)
                    is Outcome.Failure -> fail(result.error, true)
                }
            }
    }

    private suspend fun owns(
        owned: ListCopyBinding,
        window: Long,
    ): Boolean {
        val currentOwner = reader.collectionOwner.first()
        return currentOwner == owned.owner && ownsPresentation(owned) && window == generation
    }

    private fun ownsPresentation(owned: ListCopyBinding): Boolean =
        binding == owned &&
            store.generation.owns(owned.presentation) &&
            store.value.workspaceId == owned.workspaceId &&
            store.value.taskId == owned.taskId

    private fun accept(
        result: ListCatalogPage,
        requested: String?,
        anchor: Int?,
        replaceWindow: Boolean,
    ) {
        val previous = store.value.listCopy
        val page = result.page
        val retained = if (requested == null || replaceWindow) page.items else previous.items + page.items
        val count = if (requested == null) page.totalCount else previous.totalCount
        val anchorMatches = copyListAnchorMatches(result, requested, anchor)
        val valid = validCopyListPage(result, requested, revision, binding?.workspaceId, cursors)
        val projection = validCopyListProjection(retained, previous.items, page.items, count, requested)
        if (!anchorMatches || !valid || !projection) {
            fail(AppError.Conflict("Lists changed. Refresh to continue."), true)
            return
        }
        revision = page.collectionVersion
        cursor = page.nextCursor
        page.nextCursor?.let(cursors::add)
        pages++
        store.update {
            copy(
                listCopy =
                    listCopy.copy(
                        items = retained,
                        totalCount = count,
                        loading = false,
                        hasMore = cursor != null,
                        windowFull = retained.size >= ROW_LIMIT || pages >= PAGE_LIMIT,
                        requiresRefresh = false,
                        error = null,
                    ),
            )
        }
    }

    private fun fail(
        error: AppError,
        refresh: Boolean,
    ) {
        val denied =
            error is AppError.Authentication ||
                error is AppError.Access ||
                error is AppError.NotFound ||
                error is AppError.FeatureDenied
        if (denied) cursor = null
        store.update {
            copy(
                listCopy =
                    listCopy.copy(
                        items = if (denied) emptyList() else listCopy.items,
                        totalCount = if (denied) null else listCopy.totalCount,
                        hasMore = if (denied) false else listCopy.hasMore,
                        loading = false,
                        requiresRefresh = refresh,
                        error = error,
                    ),
            )
        }
    }

    private companion object {
        const val ROW_LIMIT = 200
        const val PAGE_LIMIT = 4
        const val MAX_QUERY = 500
    }
}

private fun copyListAnchorMatches(
    result: ListCatalogPage,
    requested: String?,
    anchor: Int?,
): Boolean {
    val firstAnchor =
        requested != null ||
            anchor == null ||
            result.page.items
                .firstOrNull()
                ?.id == anchor
    return result.isAnchoredWindow == (anchor != null) && firstAnchor
}

private fun validCopyListPage(
    result: ListCatalogPage,
    requested: String?,
    revision: String?,
    workspace: Int?,
    cursors: Set<String>,
): Boolean {
    val page = result.page
    val continuation = requested == null || revision == page.collectionVersion
    return continuation &&
        copyListCursorAdvances(page.nextCursor, requested, cursors) &&
        validCopyListCount(result, requested) &&
        page.collectionVersion.isNotBlank() &&
        validCopyListRows(result, workspace)
}

private fun copyListCursorAdvances(
    next: String?,
    requested: String?,
    cursors: Set<String>,
): Boolean = next == null || (next.isNotBlank() && next != requested && next !in cursors)

private fun validCopyListCount(
    result: ListCatalogPage,
    requested: String?,
): Boolean = requested != null || result.page.totalCount?.let { it >= result.page.items.size } == true

private fun validCopyListRows(
    result: ListCatalogPage,
    workspace: Int?,
): Boolean =
    result.page.items.size <= 50 &&
        result.page.items
            .map { it.id }
            .distinct()
            .size == result.page.items.size &&
        result.page.items.all { it.id > 0 && it.workspaceId == workspace }

private fun validCopyListProjection(
    retained: List<com.johnsontech.kanbantasker.core.model.ListCatalogItem>,
    previous: List<com.johnsontech.kanbantasker.core.model.ListCatalogItem>,
    incoming: List<com.johnsontech.kanbantasker.core.model.ListCatalogItem>,
    count: Int?,
    requested: String?,
): Boolean {
    if (retained.size > 200 || count == null || count < retained.size) return false
    if (requested == null) return true
    val ids = previous.map { it.id }.toSet()
    return incoming.none { it.id in ids }
}

internal data class ListCopyBinding(
    val owner: CollectionOwner,
    val presentation: Long,
    val workspaceId: Int,
    val taskId: Int,
)
