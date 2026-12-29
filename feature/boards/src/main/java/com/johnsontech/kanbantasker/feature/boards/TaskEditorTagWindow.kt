package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TagCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TagCatalogPage
import com.johnsontech.kanbantasker.core.model.TagCatalogQuery
import com.johnsontech.kanbantasker.core.model.TaskTag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** An explicitly bound editor window, without the manager's automatic owner re-opening. */
internal class TaskEditorTagWindow(
    private val reader: TagCatalogRepository,
    private val scope: CoroutineScope,
    private val publish: (TaskEditorTagWindowState) -> Unit,
    private val denied: (AppError) -> Unit,
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    var state = TaskEditorTagWindowState()
        private set
    private var owner: CollectionOwner? = null
    private var workspace = 0
    private var job: Job? = null
    private var cursor: String? = null
    private var tail: Int? = null

    fun bind(
        owner: CollectionOwner?,
        workspace: Int = 0,
    ) {
        job?.cancel()
        this.owner = owner
        this.workspace = workspace
        cursor = null
        tail = null
        update(TaskEditorTagWindowState(generation = state.generation + 1))
    }

    fun search(query: String) {
        if (query.length > 500) {
            fail(AppError.Validation("Use at most 500 characters to search tags."))
            return
        }
        job?.cancel()
        cursor = null
        tail = null
        update(TaskEditorTagWindowState(query = query, generation = state.generation + 1))
        read(false, replace = true)
    }

    fun refresh() {
        if (now() < state.retryAt) return
        job?.cancel()
        cursor = null
        tail = state.viewport?.id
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
    ): TagCatalogQuery =
        TagCatalogQuery(
            state.query,
            cursor = if (replace || preceding) null else cursor,
            anchorTagId = tagWindowForwardAnchor(preceding, replace, cursor, tail),
            beforeTagId = if (preceding) state.items.firstOrNull()?.id else null,
            collectionVersion = if (replace) null else state.collectionVersion,
        )

    private suspend fun fetch(
        owned: CollectionOwner,
        token: Long,
        request: TagCatalogQuery,
        preceding: Boolean,
        replace: Boolean,
    ) {
        if (!tagWindowReadOwns(owned, token, owner, state.generation)) return
        val result = reader.page(workspace, request, owned)
        if (!tagWindowReadOwns(owned, token, owner, state.generation)) return
        when (result) {
            is Outcome.Success -> accept(result.value, preceding, replace)
            is Outcome.Failure -> fail(result.error)
        }
    }

    private fun accept(
        result: TagCatalogPage,
        preceding: Boolean,
        replace: Boolean,
    ) {
        val current = state
        val page = result.page
        if (!replace && current.collectionVersion != page.collectionVersion) {
            fail(AppError.Conflict("Tags changed. Retry to refresh the visible window."))
            return
        }
        val combined =
            when {
                replace -> page.items
                preceding -> (page.items + current.items).distinctBy { it.id }
                else -> (current.items + page.items).distinctBy { it.id }
            }
        val retained = TagCatalogWindowPlan.retain(combined, current.viewport?.id, preceding)
        if (retained == null) {
            update(current.copy(loading = false))
            return
        }
        if (!replace && combined.size == current.items.size) {
            fail(AppError.Conflict("Tag continuation did not advance. Retry the visible window."))
            return
        }
        publishPage(result, combined, retained, preceding, replace)
    }

    private fun publishPage(
        result: TagCatalogPage,
        combined: List<TaskTag>,
        retained: List<TaskTag>,
        preceding: Boolean,
        replace: Boolean,
    ) {
        val current = state
        val page = result.page
        val headDropped = retained.firstOrNull()?.id != combined.firstOrNull()?.id
        val tailDropped = retained.lastOrNull()?.id != combined.lastOrNull()?.id
        cursor = if (preceding || tailDropped) null else page.nextCursor
        tail = retained.lastOrNull()?.id
        val publication = current.publication + 1
        update(
            current.copy(
                items = retained,
                totalCount = page.totalCount ?: current.totalCount,
                collectionVersion = page.collectionVersion,
                publication = publication,
                loading = false,
                loaded = true,
                hasEarlier = tagWindowEarlier(result, preceding, replace, headDropped, current.hasEarlier),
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

    private fun update(next: TaskEditorTagWindowState) {
        state = next
        publish(next)
    }
}

private fun tagWindowReadOwns(
    owned: CollectionOwner,
    token: Long,
    owner: CollectionOwner?,
    generation: Long,
) = token == generation && owned == owner

private fun tagWindowEarlier(
    result: TagCatalogPage,
    preceding: Boolean,
    replace: Boolean,
    headDropped: Boolean,
    hadEarlier: Boolean,
): Boolean = if (preceding) result.page.nextCursor != null else headDropped || if (replace) result.isAnchoredWindow else hadEarlier

private fun tagWindowForwardAnchor(
    preceding: Boolean,
    replace: Boolean,
    cursor: String?,
    tail: Int?,
): Int? = if (!preceding && (replace || cursor == null)) tail else null
