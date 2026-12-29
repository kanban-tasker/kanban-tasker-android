package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.ListItemPageOrder
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class ListsPagingController(
    private val repositories: ListPagingRepositories,
    workspaceIds: Flow<Int?>,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(ListsPagingState())
    val state = mutableState.asStateFlow()
    private val windows = mutableMapOf<Int, VisibleListEntry>()
    private val retention = ListWindowRetention()
    private var generation = 0L
    private var query = ""
    private var includeCompleted = true
    private var grouping = ListGrouping.MANUAL
    private val cards = ListCardPaging(repositories.reads, workspaceIds, scope, ::changeScope)

    init {
        scope.launch {
            cards.state.collect { catalog ->
                val retained = catalog.items.map { it.id }.toSet()
                if (catalog.loaded || catalog.error != null) retention.retain(retained)
                windows.keys.filter { it !in retained }.forEach(::removeWindow)
                mutableState.update { it.copy(catalog = catalog) }
            }
        }
        // Main.immediate can invoke callbacks inline; the cards field must already be assigned.
        cards.scopeObservation.start()
    }

    fun filter(
        query: String,
        includeCompleted: Boolean,
        grouping: ListGrouping,
    ) {
        if (this.query == query && this.includeCompleted == includeCompleted && this.grouping == grouping) return
        this.query = query
        this.includeCompleted = includeCompleted
        this.grouping = grouping
        renewSession()
        cards.filter(query, includeCompleted, itemOrder)
    }

    fun refresh() {
        renewSession(preserveAnchors = true)
        cards.refresh()
    }

    fun more(session: ListPageSession) {
        if (owns(session)) cards.more()
    }

    fun visible(
        session: ListPageSession,
        listIds: List<Int>,
    ) {
        if (!owns(session)) return
        val catalogIds =
            state.value.catalog.items
                .map { it.id }
                .toSet()
        val visibleIds = listIds.distinct().filter { it in catalogIds }
        visibleIds.firstOrNull()?.let(cards::rememberViewport)
        val evicted = retention.visible(visibleIds)
        evicted.forEach { listId ->
            val window = windows[listId]?.window
            retention.remember(listId, window?.viewportAnchor, window?.tagViewport)
            removeWindow(listId)
        }
        visibleIds.forEach { listId ->
            if (state.value.catalog.items
                    .any { it.id == listId } &&
                listId !in windows
            ) {
                openWindow(session, listId)
            }
        }
    }

    fun window(target: ListPageTarget): ListVisibleWindow? = if (owns(target.session)) windows[target.listId]?.window else null

    fun owns(session: ListPageSession): Boolean = state.value.session == session

    fun edge(action: ListPagedAction.CatalogEdge) {
        if (!owns(action.session) || state.value.catalog.publication != action.publication) return

        if (action.earlier) cards.earlier() else cards.more()
    }

    private fun changeScope(next: ListReadScope?) {
        val previousAccount =
            state.value.session
                ?.owner
                ?.let { it.environment to it.accountId }
        val nextAccount = next?.owner?.let { it.environment to it.accountId }
        if (nextAccount == null || (previousAccount != null && previousAccount != nextAccount)) {
            query = ""
        }
        clearWindows()
        generation++
        mutableState.value = ListsPagingState(session = next?.let { ListPageSession(it.owner, it.workspaceId, generation) })
        // The pager prepares the new query before this callback, then starts only that query.
        if (next != null) cards.filter(query, includeCompleted, itemOrder)
    }

    private fun renewSession(preserveAnchors: Boolean = false) {
        clearWindows(preserveAnchors)
        generation++
        mutableState.update { it.copy(session = it.session?.copy(generation = generation), windows = emptyMap()) }
    }

    private fun openWindow(
        session: ListPageSession,
        listId: Int,
    ) {
        val windowScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
        val selectedQuery =
            ListItemPageQuery(session.workspaceId, listId, query, includeCompleted, itemOrder, anchorItemId = retention.anchor(listId))
        val window = ListVisibleWindow(repositories, session.owner, selectedQuery, grouping, windowScope, retention.tag(listId))
        val entry = VisibleListEntry(windowScope, window)
        windows[listId] = entry
        windowScope.launch {
            window.state.collect { result ->
                if (owns(session) && windows[listId] === entry) mutableState.update { it.copy(windows = it.windows + (listId to result)) }
            }
        }
    }

    private fun removeWindow(listId: Int) {
        windows.remove(listId)?.let {
            it.window.close()
            it.scope.cancel()
        }
        mutableState.update { it.copy(windows = it.windows - listId) }
    }

    private fun clearWindows(preserveAnchors: Boolean = false) {
        if (preserveAnchors) {
            windows.forEach { (id, entry) ->
                retention.remember(id, entry.window.viewportAnchor, entry.window.tagViewport)
            }
        }
        windows.keys.toList().forEach(::removeWindow)
        if (preserveAnchors) retention.clearWindows() else retention.clear()
    }

    private val itemOrder: ListItemPageOrder
        get() = if (grouping == ListGrouping.DUE_DATE) ListItemPageOrder.DUE else ListItemPageOrder.MANUAL
}

private data class VisibleListEntry(
    val scope: CoroutineScope,
    val window: ListVisibleWindow,
)
