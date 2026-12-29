package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ColumnCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPage
import com.johnsontech.kanbantasker.core.model.ConfiguredColumnPageQuery
import com.johnsontech.kanbantasker.core.model.KanbanColumn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** One editor presentation's discovery window; selected columns are held separately. */
internal class TaskEditorColumnWindow(
    private val reader: ColumnCatalogRepository,
    private val scope: CoroutineScope,
    private val publish: (TaskEditorColumnWindowState) -> Unit,
    private val denied: (AppError) -> Unit,
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    var state = TaskEditorColumnWindowState()
        private set
    private var owner: CollectionOwner? = null
    private var workspace = 0
    private var board = 0
    private var job: Job? = null
    private var cursor: String? = null
    private var anchor: Int? = null

    fun bind(
        owner: CollectionOwner?,
        workspace: Int = 0,
        board: Int = 0,
    ) {
        job?.cancel()
        this.owner = owner
        this.workspace = workspace
        this.board = board
        cursor = null
        anchor = null
        update(TaskEditorColumnWindowState(generation = state.generation + 1))
    }

    fun search(query: String) {
        if (query.length > 500) {
            fail(AppError.Validation("Use at most 500 characters to search columns."))
            return
        }
        job?.cancel()
        cursor = null
        anchor = null
        update(TaskEditorColumnWindowState(query = query, generation = state.generation + 1))
        read(false, replace = true)
    }

    fun refresh() {
        if (now() < state.retryAt) return
        job?.cancel()
        cursor = null
        anchor = state.viewport?.id
        update(state.copy(generation = state.generation + 1, loading = false))
        read(false, replace = true)
    }

    fun observe(viewport: EditorCatalogViewport) {
        if (viewport.generation != state.generation || viewport.publication != state.publication) return
        if (state.items.any { it.id == viewport.id }) update(state.copy(viewport = viewport))
    }

    fun more(preceding: Boolean) {
        val available = if (preceding) state.hasEarlier else state.hasMore
        if (available && state.error == null) read(preceding)
    }

    fun admits(
        generation: Long,
        publication: Long,
        id: Int,
    ): Boolean =
        generation == state.generation &&
            publication == state.publication &&
            !state.loading &&
            state.error == null &&
            state.items.any { it.id == id }

    private fun read(
        preceding: Boolean,
        replace: Boolean = false,
    ) {
        val owned = owner ?: return
        if (state.loading || now() < state.retryAt) return
        val token = state.generation
        val request = request(preceding, replace)
        update(state.copy(loading = true, error = null))
        job = scope.launch { fetch(owned, token, request, preceding, replace) }
    }

    private fun request(
        preceding: Boolean,
        replace: Boolean,
    ): ConfiguredColumnPageQuery =
        ConfiguredColumnPageQuery(
            state.query,
            cursor = if (replace || preceding) null else cursor,
            anchorColumnId = if (preceding) null else anchor,
            beforeColumnId = if (preceding) state.items.firstOrNull()?.id else null,
        )

    private suspend fun fetch(
        owned: CollectionOwner,
        token: Long,
        request: ConfiguredColumnPageQuery,
        preceding: Boolean,
        replace: Boolean,
    ) {
        if (!columnWindowReadOwns(owned, token, owner, state.generation)) return
        val result = reader.window(workspace, board, request, owned)
        if (!columnWindowReadOwns(owned, token, owner, state.generation)) return
        when (result) {
            is Outcome.Success -> accept(result.value, preceding, replace)
            is Outcome.Failure -> fail(result.error)
        }
    }

    private fun accept(
        result: ConfiguredColumnPage,
        preceding: Boolean,
        replace: Boolean,
    ) {
        val current = state
        val page = result.page
        if (!replace && current.collectionVersion != page.collectionVersion) {
            fail(AppError.Conflict("Columns changed. Retry to refresh the visible window."))
            return
        }
        val combined =
            when {
                replace -> page.items
                preceding -> (page.items + current.items).distinctBy { it.id }
                else -> (current.items + page.items).distinctBy { it.id }
            }
        val retained = TaskEditorColumnWindowPlan.retain(combined, current.viewport?.id, preceding)
        if (retained == null) {
            update(current.copy(loading = false))
            return
        }
        if (!replace && combined.size == current.items.size) {
            fail(AppError.Conflict("Column continuation did not advance. Retry the visible window."))
            return
        }
        publishPage(result, combined, retained, preceding, replace)
    }

    private fun publishPage(
        result: ConfiguredColumnPage,
        combined: List<KanbanColumn>,
        retained: List<KanbanColumn>,
        preceding: Boolean,
        replace: Boolean,
    ) {
        val current = state
        val page = result.page
        val headDropped = retained.firstOrNull()?.id != combined.firstOrNull()?.id
        val tailDropped = retained.lastOrNull()?.id != combined.lastOrNull()?.id
        cursor = if (preceding || tailDropped) null else page.nextCursor
        anchor = if (cursor == null) retained.lastOrNull()?.id else anchor
        val publication = current.publication + 1
        update(
            current.copy(
                items = retained,
                totalCount = page.totalCount ?: current.totalCount,
                collectionVersion = page.collectionVersion,
                publication = publication,
                loading = false,
                loaded = true,
                hasEarlier = columnWindowEarlier(result, preceding, replace, headDropped, current.hasEarlier),
                hasMore = if (preceding) current.hasMore || tailDropped else page.nextCursor != null,
                viewport =
                    current.viewport
                        ?.takeIf { saved -> retained.any { it.id == saved.id } }
                        ?.copy(generation = current.generation, publication = publication),
                error = null,
                retryAt = 0,
            ),
        )
    }

    private fun fail(error: AppError) {
        val deniedAuthority = error is AppError.Authentication || error is AppError.Access || error is AppError.FeatureDenied
        val deadline = (error as? AppError.RateLimited)?.retryAfterMillis?.coerceAtLeast(1000) ?: 0
        cursor = null
        anchor = state.items.lastOrNull()?.id
        update(
            state.copy(
                items = if (deniedAuthority) emptyList() else state.items,
                collectionVersion = if (deniedAuthority) null else state.collectionVersion,
                loading = false,
                error = error,
                retryAt = now() + deadline,
            ),
        )
        if (deniedAuthority) denied(error)
    }

    private fun update(next: TaskEditorColumnWindowState) {
        state = next
        publish(next)
    }
}

private fun columnWindowReadOwns(
    owned: CollectionOwner,
    token: Long,
    owner: CollectionOwner?,
    generation: Long,
) = token == generation && owned == owner

private fun columnWindowEarlier(
    result: ConfiguredColumnPage,
    preceding: Boolean,
    replace: Boolean,
    headDropped: Boolean,
    hadEarlier: Boolean,
): Boolean = if (preceding) result.page.nextCursor != null else headDropped || if (replace) result.isAnchoredWindow else hadEarlier
