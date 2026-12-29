package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Saved rows belong to an editor open; durable upload jobs do not belong to this window. */
internal class TaskAttachmentWindow(
    private val reader: BoardTaskRepository,
    private val store: TaskEditorStateStore,
    private val scope: CoroutineScope,
    private val nowMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var owner: CollectionOwner? = null
    private var editorGeneration = 0L
    private var query: TaskAttachmentPageQuery? = null
    private var identity = 0L
    private var readIdentity = 0L
    private var job: Job? = null
    private var visibleIds = emptySet<Int>()
    private var viewportId: Int? = null
    private var pinnedId: Int? = null
    private val state get() = store.value.attachmentCatalog

    fun configure(
        authority: CollectionOwner?,
        generation: Long = 0,
    ) {
        cancelRead()
        owner = authority
        editorGeneration = generation
        query = null
        visibleIds = emptySet()
        viewportId = null
        pinnedId = null
        identity++
        store.update { copy(attachmentCatalog = TaskAttachmentWindowState(identity = identity)) }
        if (authority == null) return
        val workspace = store.value.workspaceId ?: return
        val task = store.value.taskId ?: return
        query = TaskAttachmentPageQuery(workspace, task)
    }

    fun isCurrent(
        expected: Long = identity,
        read: Long? = null,
    ): Boolean {
        val request = query ?: return false
        val currentRead = read == null || read == readIdentity
        val currentWindow = owner != null && expected == identity
        val currentEditor = store.generation.owns(editorGeneration)
        val currentTask = store.value.workspaceId == request.workspaceId && store.value.taskId == request.taskId
        return currentRead && currentWindow && currentEditor && currentTask
    }

    fun viewport(
        expected: Long,
        ids: List<Int>,
    ) {
        if (!isCurrent(expected)) return
        val retained = state.items.map { it.id }.toSet()
        visibleIds = ids.filter(retained::contains).toSet()
        viewportId = ids.firstOrNull(retained::contains)
    }

    fun pin(id: Int?) {
        pinnedId = id
    }

    fun refresh() {
        if (!isCurrent() || nowMillis() < state.retryNotBeforeMillis) return
        cancelRead()
        val firstProtected = state.items.firstOrNull { it.id in protectedIds }?.id
        val request = requireNotNull(query).copy(anchorAttachmentId = firstProtected ?: viewportId)
        start(request, replace = true)
    }

    fun more(
        expected: Long,
        preceding: Boolean,
    ) {
        if (!isCurrent(expected) || state.loading || state.error != null) return
        val available = if (preceding) state.hasEarlier else state.hasMore
        if (!available || nowMillis() < state.retryNotBeforeMillis) return
        val request =
            requireNotNull(query).copy(
                anchorAttachmentId = if (preceding) null else state.items.lastOrNull()?.id,
                beforeAttachmentId = if (preceding) state.items.firstOrNull()?.id else null,
                collectionVersion = state.collectionVersion,
            )
        start(request, replace = false)
    }

    fun acknowledgedDelete(id: Int) {
        if (!isCurrent()) return
        cancelRead()
        val old = state
        val index = old.items.indexOfFirst { it.id == id }
        val rows = old.items.filterNot { it.id == id }
        if (viewportId == id) viewportId = rows.getOrNull(index.coerceAtLeast(0))?.id ?: rows.lastOrNull()?.id
        visibleIds = visibleIds - id
        if (pinnedId == id) pinnedId = null
        store.update {
            copy(
                attachmentCatalog =
                    old.copy(
                        items = rows,
                        totalCount = if (index >= 0) old.totalCount?.let { (it - 1).coerceAtLeast(0) } else old.totalCount,
                        loading = false,
                    ),
            )
        }
    }

    private fun cancelRead() {
        readIdentity++
        job?.cancel()
        job = null
        store.update { copy(attachmentCatalog = attachmentCatalog.copy(loading = false)) }
    }

    private fun start(
        request: TaskAttachmentPageQuery,
        replace: Boolean,
    ) {
        val authority = owner ?: return
        val read = ++readIdentity
        store.update { copy(attachmentCatalog = attachmentCatalog.copy(loading = true, error = null)) }
        job =
            scope.launch {
                if (!isCurrent(read = read)) return@launch
                val result = reader.attachmentPage(authority, request)
                if (!isCurrent(read = read)) return@launch
                when (result) {
                    is Outcome.Success -> acceptReplacement(result.value, request, read, replace)
                    is Outcome.Failure ->
                        when {
                            TaskAttachmentWindowPlan.shouldRebase(result.error, replace) -> refresh()
                            TaskAttachmentWindowPlan.shouldConfirmAnchor(result.error, request) -> proveMissingAnchor(request, read)
                            else -> fail(result.error)
                        }
                }
            }
    }

    private suspend fun acceptReplacement(
        first: TaskAttachmentPage,
        request: TaskAttachmentPageQuery,
        read: Long,
        replace: Boolean,
        excludedId: Int? = null,
    ) {
        var candidate = first
        // A refresh may restore protected rows using at most the retained-window budget, never drain a catalog.
        if (replace) {
            repeat(TaskAttachmentWindowPlan.LIMIT / TaskAttachmentWindowPlan.PAGE_SIZE - 1) {
                if (candidate.page.items
                        .map { it.id }
                        .containsAll(protectedIds - setOfNotNull(excludedId))
                ) {
                    return@repeat
                }
                val cursor = candidate.page.nextCursor ?: return@repeat
                val next =
                    reader.attachmentPage(
                        requireNotNull(owner),
                        request.copy(cursor = cursor, collectionVersion = candidate.page.collectionVersion),
                    )
                if (!isCurrent(read = read)) return
                when (next) {
                    is Outcome.Success ->
                        candidate =
                            candidate.copy(
                                page =
                                    candidate.page.copy(
                                        items = candidate.page.items + next.value.page.items,
                                        nextCursor = next.value.page.nextCursor,
                                    ),
                            )
                    is Outcome.Failure -> {
                        fail(next.error)
                        return
                    }
                }
            }
        }
        if (isCurrent(read = read)) publish(candidate, request.beforeAttachmentId != null, replace, excludedId)
    }

    private fun publish(
        result: TaskAttachmentPage,
        preceding: Boolean,
        replace: Boolean,
        excludedId: Int? = null,
    ) {
        val old = state
        if (!replace && old.collectionVersion != result.page.collectionVersion) {
            fail(AppError.Conflict("Attachments changed. Refresh to continue."))
            return
        }
        val incoming = result.page.items
        val combined = TaskAttachmentWindowPlan.combine(old.items, incoming, preceding, replace)
        val retained = TaskAttachmentWindowPlan.retain(combined, protectedIds - setOfNotNull(excludedId), preceding)
        if (retained == null) {
            fail(AppError.Conflict("Visible files changed. Their previous window is retained; refresh to reconcile."))
            return
        }
        val droppedHead = combined.firstOrNull()?.id != retained.firstOrNull()?.id
        val droppedTail = combined.lastOrNull()?.id != retained.lastOrNull()?.id
        val earlier = TaskAttachmentWindowPlan.hasEarlier(old.hasEarlier, result, preceding, replace, droppedHead)
        val later = TaskAttachmentWindowPlan.hasMore(old.hasMore, result.page.nextCursor, preceding, droppedTail)
        if (excludedId != null) {
            visibleIds = visibleIds - excludedId
            if (viewportId == excludedId) viewportId = retained.firstOrNull { it.id in visibleIds }?.id ?: retained.firstOrNull()?.id
            if (pinnedId == excludedId) pinnedId = null
        }
        store.update {
            copy(
                attachmentCatalog =
                    old.copy(
                        items = retained,
                        totalCount = result.page.totalCount ?: old.totalCount,
                        collectionVersion = result.page.collectionVersion,
                        loaded = true,
                        loading = false,
                        hasEarlier = earlier,
                        hasMore = later,
                        error = null,
                        authorityLost = false,
                        retryNotBeforeMillis = 0,
                    ),
            )
        }
    }

    private suspend fun proveMissingAnchor(
        request: TaskAttachmentPageQuery,
        read: Long,
    ) {
        val proof = reader.attachmentPage(requireNotNull(owner), requireNotNull(query))
        if (!isCurrent(read = read)) return
        when (proof) {
            is Outcome.Failure -> fail(proof.error, unconfirmed = true)
            is Outcome.Success -> {
                val neighbor = TaskAttachmentWindowPlan.survivingNeighbor(state.items, protectedIds, request.anchorAttachmentId)
                if (neighbor == null) {
                    publish(proof.value, preceding = false, replace = true, excludedId = request.anchorAttachmentId)
                } else {
                    val nearbyRequest =
                        requireNotNull(query).copy(
                            anchorAttachmentId = neighbor,
                            collectionVersion = proof.value.page.collectionVersion,
                        )
                    val nearby = reader.attachmentPage(requireNotNull(owner), nearbyRequest)
                    if (!isCurrent(read = read)) return
                    when (nearby) {
                        is Outcome.Success ->
                            acceptReplacement(
                                nearby.value,
                                nearbyRequest,
                                read,
                                replace = true,
                                excludedId = request.anchorAttachmentId,
                            )
                        is Outcome.Failure -> fail(nearby.error)
                    }
                }
            }
        }
    }

    private val protectedIds get() = visibleIds + setOfNotNull(pinnedId)

    private fun fail(
        error: AppError,
        unconfirmed: Boolean = false,
    ) {
        val denied = state.authorityLost || TaskAttachmentWindowPlan.isDenied(error, unconfirmed)
        if (denied) {
            visibleIds = emptySet()
            viewportId = null
            pinnedId = null
        }
        val cooldown = (error as? AppError.RateLimited)?.retryAfterMillis?.coerceAtLeast(1000) ?: 0
        store.update {
            copy(
                attachmentCatalog = TaskAttachmentWindowPlan.failedState(attachmentCatalog, error, denied, nowMillis() + cooldown),
                downloadedAttachment = if (denied) null else downloadedAttachment,
                downloadedAttachmentDisposition = if (denied) null else downloadedAttachmentDisposition,
                attachmentBusy = if (denied) false else attachmentBusy,
            )
        }
    }
}
