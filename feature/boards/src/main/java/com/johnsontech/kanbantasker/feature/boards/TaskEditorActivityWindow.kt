package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TaskActivityRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskActivityPage
import com.johnsontech.kanbantasker.core.model.TaskActivityPageQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class TaskEditorActivityWindowState(
    val items: List<TaskActivityEntry> = emptyList(),
    val totalCount: Int? = null,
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

/** Newest-first server order; comment drafts are held outside the bounded discovery rows. */
internal class TaskEditorActivityWindow(
    private val reader: TaskActivityRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
) {
    private var owner: CollectionOwner? = null
    private var token = 0L
    private var taskId = 0
    private var workspace = 0
    private var cursor: String? = null
    private var job: Job? = null
    val state get() = store.value.activityCatalog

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
        publish(TaskEditorActivityWindowState(identity = state.identity + 1))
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
        if (identity != state.identity || state.error != null) return
        if (if (preceding) state.hasEarlier else state.hasMore) read(preceding, false, null)
    }

    fun observe(viewport: EditorCatalogViewport) {
        if (viewport.generation != state.identity || viewport.publication != state.publication) return
        if (state.items.any { it.id == viewport.id }) publish(state.copy(viewport = viewport))
    }

    fun admits(id: Int): Boolean =
        owns(state.identity) && !state.loading && state.error == null && state.loaded && state.items.any { it.id == id }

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
        val query = activityWindowQuery(workspace, taskId, state, cursor, preceding, replace, anchor)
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
        result: TaskActivityPage,
        preceding: Boolean,
        replace: Boolean,
    ) {
        if (activityWindowVersionChanged(state, result, replace)) {
            fail(AppError.Conflict("Activity changed. Refresh before continuing."))
            return
        }
        val combined = combineActivityWindowRows(state.items, result.page.items, replace, preceding)
        if (activityWindowDidNotAdvance(state, result, replace, combined.size)) {
            fail(AppError.Conflict("Activity page did not advance. Refresh before continuing."))
            return
        }
        cursor = if (preceding || combined.size > 300) null else result.page.nextCursor
        publish(
            state.copy(
                items = if (preceding) combined.take(300) else combined.takeLast(300),
                totalCount = result.page.totalCount ?: state.totalCount.takeUnless { replace },
                collectionVersion = result.page.collectionVersion,
                publication = state.publication + 1,
                loaded = true,
                loading = false,
                error = null,
                hasEarlier = activityWindowHasEarlier(state, result, replace, combined.size),
                hasMore = activityWindowHasMore(state, result, preceding, combined.size),
            ),
        )
        if (preceding && result.page.items.isEmpty()) publish(state.copy(hasEarlier = false))
    }

    private fun fail(error: AppError) {
        val denied = error is AppError.Access || error is AppError.Authentication || error is AppError.FeatureDenied
        val rate = error as? AppError.RateLimited
        publish(
            if (denied) {
                TaskEditorActivityWindowState(identity = state.identity + 1, error = error)
            } else {
                state.copy(loading = false, error = error, retryAt = rate?.let { now() + it.retryAfterMillis } ?: 0)
            },
        )
    }

    private fun publish(next: TaskEditorActivityWindowState) = store.update { copy(activityCatalog = next) }

    private fun now() = System.nanoTime() / 1_000_000L
}

@Suppress("LongParameterList") // Query construction captures the immutable window request frame.
private fun activityWindowQuery(
    workspace: Int,
    taskId: Int,
    state: TaskEditorActivityWindowState,
    cursor: String?,
    preceding: Boolean,
    replace: Boolean,
    anchor: Int?,
): TaskActivityPageQuery {
    val forwardAnchor = if (!replace && !preceding && cursor == null) state.items.lastOrNull()?.id else null
    return TaskActivityPageQuery(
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

private fun combineActivityWindowRows(
    current: List<TaskActivityEntry>,
    incoming: List<TaskActivityEntry>,
    replace: Boolean,
    preceding: Boolean,
): List<TaskActivityEntry> =
    when {
        replace -> incoming
        preceding -> (incoming + current).distinctBy(TaskActivityEntry::id)
        else -> (current + incoming).distinctBy(TaskActivityEntry::id)
    }

private fun activityWindowVersionChanged(
    state: TaskEditorActivityWindowState,
    result: TaskActivityPage,
    replace: Boolean,
): Boolean = !replace && state.collectionVersion != result.page.collectionVersion

private fun activityWindowDidNotAdvance(
    state: TaskEditorActivityWindowState,
    result: TaskActivityPage,
    replace: Boolean,
    size: Int,
): Boolean = !replace && state.items.size == size && result.page.nextCursor != null

private fun activityWindowHasEarlier(
    state: TaskEditorActivityWindowState,
    result: TaskActivityPage,
    replace: Boolean,
    size: Int,
): Boolean = if (replace) result.isAnchoredWindow else state.hasEarlier || size > 300

private fun activityWindowHasMore(
    state: TaskEditorActivityWindowState,
    result: TaskActivityPage,
    preceding: Boolean,
    size: Int,
): Boolean = if (preceding) state.hasMore || size > 300 else result.page.nextCursor != null
