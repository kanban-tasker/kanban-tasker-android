package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskChecklistRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskChecklistPage
import com.johnsontech.kanbantasker.core.model.TaskChecklistPageQuery
import com.johnsontech.kanbantasker.core.model.TaskStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class TaskEditorChecklistWindowState(
    val items: List<TaskStep> = emptyList(),
    val totalCount: Int? = null,
    val completedCount: Int? = null,
    val collectionVersion: String? = null,
    val identity: Long = 0,
    val publication: Long = 0,
    val loaded: Boolean = false,
    val loading: Boolean = false,
    val hasEarlier: Boolean = false,
    val hasMore: Boolean = false,
    val error: AppError? = null,
    val retryAt: Long = 0,
    val viewport: EditorCatalogViewport? = null,
)

/** Server-owned checklist order, with finite retained rows and independent selected edit drafts. */
internal class TaskEditorChecklistWindow(
    private val reader: TaskChecklistRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
) {
    private var owner: CollectionOwner? = null
    private var token = 0L
    private var taskId = 0
    private var workspace = 0
    private var cursor: String? = null
    private var job: Job? = null
    val state get() = store.value.checklistCatalog

    fun bind(
        next: CollectionOwner?,
        nextToken: Long = 0,
    ) {
        val sameScope = owner == next && token == nextToken && taskId == store.value.taskId
        if (next != null && sameScope) return
        job?.cancel()
        owner = next
        token = nextToken
        taskId = store.value.taskId ?: 0
        workspace = store.value.workspaceId ?: 0
        cursor = null
        publish(TaskEditorChecklistWindowState(identity = state.identity + 1))
        if (next != null && taskId > 0) refresh()
    }

    fun refresh(anchor: Int? = state.viewport?.id) {
        if (now() < state.retryAt) return
        job?.cancel()
        cursor = null
        publish(state.copy(identity = state.identity + 1, loading = false, error = null))
        read(preceding = false, replace = true, anchor = anchor)
    }

    fun more(
        preceding: Boolean,
        identity: Long,
    ) {
        if (identity != state.identity || state.error != null || store.value.auxiliaryBusy) return
        if (if (preceding) state.hasEarlier else state.hasMore) read(preceding, false, null)
    }

    fun observe(viewport: EditorCatalogViewport) {
        if (viewport.generation != state.identity || viewport.publication != state.publication) return
        if (state.items.any { it.id == viewport.id }) publish(state.copy(viewport = viewport))
    }

    fun admits(
        id: Int,
        identity: Long = state.identity,
    ): Boolean = owns(identity) && !state.loading && state.error == null && state.loaded && state.items.any { it.id == id }

    /** Keep the current window and viewport stable while a field-only write is reconciled. */
    fun replaceStep(step: TaskStep) {
        val previous = state.items.firstOrNull { it.id == step.id } ?: return
        val delta = (if (step.isComplete) 1 else 0) - (if (previous.isComplete) 1 else 0)
        publish(
            state.copy(
                items = state.items.map { if (it.id == step.id) step else it },
                completedCount = state.completedCount?.let { (it + delta).coerceIn(0, state.totalCount ?: Int.MAX_VALUE) },
                publication = state.publication + 1,
            ),
        )
    }

    private fun owns(identity: Long): Boolean =
        owner != null &&
            store.generation.owns(token) &&
            owner == store.value.catalogs.owner &&
            taskId == store.value.taskId &&
            identity == state.identity

    private fun read(
        preceding: Boolean,
        replace: Boolean,
        anchor: Int?,
    ) {
        val actor = owner ?: return
        val identity = state.identity
        if (!owns(identity) || state.loading || now() < state.retryAt) return
        val query = checklistPageQuery(workspace, taskId, state, cursor, preceding, replace, anchor)
        publish(state.copy(loading = true, error = null))
        job =
            scope.launch {
                if (!owns(identity)) return@launch
                val result = reader.page(actor, query)
                if (!owns(identity)) return@launch
                when (result) {
                    is Outcome.Success -> accept(result.value, preceding, replace)
                    is Outcome.Failure -> fail(result.error)
                }
            }
    }

    private fun accept(
        result: TaskChecklistPage,
        preceding: Boolean,
        replace: Boolean,
    ) {
        val page = result.page
        if (checklistVersionChanged(state, result, replace)) {
            fail(AppError.Conflict("Checklist changed. Refresh before continuing."))
            return
        }
        val combined = combineChecklistRows(state.items, page.items, replace, preceding)
        if (checklistDidNotAdvance(state, result, replace, combined.size)) {
            fail(AppError.Conflict("Checklist page did not advance. Refresh before continuing."))
            return
        }
        val retained = if (preceding) combined.take(300) else combined.takeLast(300)
        cursor = if (preceding || combined.size > 300) null else page.nextCursor
        publish(
            state.copy(
                items = retained,
                totalCount = checklistWindowCount(page.totalCount, state.totalCount, replace),
                completedCount = checklistWindowCount(result.completedCount, state.completedCount, replace),
                collectionVersion = page.collectionVersion,
                publication = state.publication + 1,
                loaded = true,
                loading = false,
                hasEarlier = checklistHasEarlier(state, result, replace, combined.size),
                hasMore = checklistHasMore(state, result, preceding, combined.size),
                error = null,
            ),
        )
        if (preceding && page.items.isEmpty()) publish(state.copy(hasEarlier = false))
    }

    private fun fail(error: AppError) {
        val rate = error as? AppError.RateLimited
        val denied = error is AppError.Access || error is AppError.Authentication || error is AppError.FeatureDenied
        publish(
            if (denied) {
                TaskEditorChecklistWindowState(identity = state.identity + 1, error = error)
            } else {
                state.copy(loading = false, error = error, retryAt = rate?.let { now() + it.retryAfterMillis } ?: 0)
            },
        )
    }

    private fun publish(next: TaskEditorChecklistWindowState) =
        store.update {
            val ids = next.items.map(TaskStep::id)
            copy(checklistCatalog = next, checklistOrder = checklistOrder.copy(authoritativeIds = ids, draftIds = ids))
        }

    private fun now() = System.nanoTime() / 1_000_000L
}

@Suppress("LongParameterList") // Query construction captures the immutable window request frame.
private fun checklistPageQuery(
    workspace: Int,
    taskId: Int,
    state: TaskEditorChecklistWindowState,
    cursor: String?,
    preceding: Boolean,
    replace: Boolean,
    anchor: Int?,
): TaskChecklistPageQuery {
    val forwardAnchor = if (!replace && !preceding && cursor == null) state.items.lastOrNull()?.id else null
    return TaskChecklistPageQuery(
        workspace,
        taskId,
        cursor.takeUnless { preceding || replace },
        anchor ?: forwardAnchor,
        state.items
            .firstOrNull()
            ?.id
            .takeIf { preceding },
        state.collectionVersion.takeUnless { replace },
    )
}

private fun combineChecklistRows(
    current: List<TaskStep>,
    incoming: List<TaskStep>,
    replace: Boolean,
    preceding: Boolean,
): List<TaskStep> =
    when {
        replace -> incoming
        preceding -> (incoming + current).distinctBy(TaskStep::id)
        else -> (current + incoming).distinctBy(TaskStep::id)
    }

private fun checklistWindowCount(
    incoming: Int?,
    previous: Int?,
    replace: Boolean,
): Int? = incoming ?: previous.takeUnless { replace }

private fun checklistHasEarlier(
    state: TaskEditorChecklistWindowState,
    result: TaskChecklistPage,
    replace: Boolean,
    size: Int,
): Boolean =
    when {
        size > 300 -> true
        result.page.totalCount == size -> false
        replace -> result.isAnchoredWindow
        else -> state.hasEarlier
    }

private fun checklistHasMore(
    state: TaskEditorChecklistWindowState,
    result: TaskChecklistPage,
    preceding: Boolean,
    size: Int,
): Boolean = if (preceding) state.hasMore || size > 300 else result.page.nextCursor != null

private fun checklistVersionChanged(
    state: TaskEditorChecklistWindowState,
    result: TaskChecklistPage,
    replace: Boolean,
): Boolean = !replace && state.collectionVersion != result.page.collectionVersion

private fun checklistDidNotAdvance(
    state: TaskEditorChecklistWindowState,
    result: TaskChecklistPage,
    replace: Boolean,
    size: Int,
): Boolean = !replace && state.items.size == size && result.page.nextCursor != null
