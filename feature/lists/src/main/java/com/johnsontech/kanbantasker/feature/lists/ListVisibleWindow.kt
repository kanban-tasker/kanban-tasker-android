package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.ListTagGroupKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One on-demand list window; tag expansion never starts reads for the other groups. */
internal class ListVisibleWindow(
    private val repositories: ListPagingRepositories,
    private val owner: CollectionOwner,
    private val query: ListItemPageQuery,
    grouping: ListGrouping,
    parentScope: CoroutineScope,
    restoredTag: ListTagWindowViewport? = null,
) {
    private val scope = CoroutineScope(parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job]))
    private val mutableState = MutableStateFlow(ListVisibleWindowState())
    val state = mutableState.asStateFlow()
    private val items = if (grouping == ListGrouping.TAG) null else ListItemPaging(repositories.reads, repositories.positions, scope)
    private val tags = if (grouping == ListGrouping.TAG) ListTagPaging(repositories.tags, repositories.reads, scope) else null
    private val expanded = mutableMapOf<ListTagGroupKey, ExpandedGroup>()

    val viewportAnchor: Int?
        get() = items?.viewportAnchor

    val tagViewport: ListTagWindowViewport?
        get() = tags?.viewportCheckpoint?.let { ListTagWindowViewport(it, expanded[tags.viewportGroup]?.items?.viewportCheckpoint) }

    init {
        items?.let { window ->
            scope.launch { window.state.collect { result -> mutableState.update { it.copy(items = result) } } }
            window.open(owner, query)
        }
        tags?.let { window ->
            var restored = false
            var initialExpansionUsed = restoredTag != null
            scope.launch {
                window.state.collect { result ->
                    val retained = result.groups.map { it.key }.toSet()
                    expanded.keys.filter { it !in retained }.forEach(::collapse)
                    result.groups.forEach { group -> expanded[group.key]?.source?.renew(group.key) }
                    mutableState.update { it.copy(tags = result) }
                    val key = result.restoredGroup
                    if (!restored && key != null && restoredTag?.items != null) {
                        restored = true
                        expand(key, restoredTag.items)
                    }
                    if (!initialExpansionUsed && result.loaded && !result.loading) {
                        initialExpansionUsed = true
                        result.groups
                            .firstOrNull()
                            ?.key
                            ?.let(::expand)
                    }
                }
            }
            window.open(owner, query, restoredTag?.header)
        }
    }

    fun close() {
        expanded.keys.toList().forEach(::collapse)
        scope.cancel()
        mutableState.value = ListVisibleWindowState()
    }

    fun more(group: ListTagGroupKey? = null) = if (group == null) items?.more() ?: tags?.more() else expanded[group]?.items?.more()

    fun rememberGroup(group: ListTagGroupKey) = tags?.rememberViewport(group)

    fun edge(action: ListPagedAction.WindowEdge) {
        val itemPager = if (action.group == null) items else expanded[action.group]?.items
        if (itemPager != null) {
            if (itemPager.state.value.publication != action.publication) return

            if (action.earlier) itemPager.earlier() else itemPager.more()
        } else if (action.group == null && tags?.state?.value?.publication == action.publication) {
            if (action.earlier) tags.earlier() else tags.more()
        }
    }

    fun refresh(group: ListTagGroupKey?) {
        if (group != null &&
            expanded[group]
                ?.items
                ?.state
                ?.value
                ?.refreshRequired == true
        ) {
            refreshGroups()
            return
        }

        when {
            group != null -> expanded[group]?.items?.refresh()
            tags != null -> refreshGroups()
            else -> refreshItems()
        }
    }

    fun refreshItems() = items?.refresh()

    fun rememberItem(
        itemId: Int,
        group: ListTagGroupKey? = null,
    ) {
        if (group == null) {
            items?.rememberViewport(itemId)
        } else {
            tags?.rememberViewport(group)
            expanded[group]?.items?.rememberViewport(itemId)
        }
    }

    fun move(
        itemId: Int,
        direction: Int,
    ) = items?.move(itemId, direction)

    fun refreshGroups() {
        expanded.keys.toList().forEach(::collapse)
        tags?.refresh()
    }

    fun toggleGroup(key: ListTagGroupKey) {
        tags?.rememberViewport(key)
        if (key in expanded) collapse(key) else expand(key)
    }

    private fun expand(
        requestedKey: ListTagGroupKey,
        checkpoint: ListItemViewport? = null,
    ) {
        val groups = state.value.tags ?: return
        if (groups.loading || groups.refreshRequired) return
        val key = groups.groups.firstOrNull { it.key == requestedKey }?.key ?: return
        if (expanded.size >= ListPagingLimits.EXPANDED_GROUPS_PER_LIST) {
            mutableState.update { it.copy(expansionLimitReached = true) }
            return
        }
        val groupScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
        val source = ListTagItemSource(repositories.tags, key)
        val window = ListItemPaging(repositories.reads, repositories.positions, groupScope, source)
        val entry = ExpandedGroup(groupScope, window, source)
        expanded[key] = entry
        mutableState.update {
            it.copy(
                groupItems = it.groupItems + (key to ListItemPagingState(loading = true)),
                expansionLimitReached = false,
            )
        }
        groupScope.launch {
            window.state.collect { result ->
                if (expanded[key] === entry) mutableState.update { it.copy(groupItems = it.groupItems + (key to result)) }
            }
        }
        window.open(owner, query, checkpoint)
    }

    private fun collapse(key: ListTagGroupKey) {
        expanded.remove(key)?.scope?.cancel()
        mutableState.update { it.copy(groupItems = it.groupItems - key, expansionLimitReached = false) }
    }
}

private data class ExpandedGroup(
    val scope: CoroutineScope,
    val items: ListItemPaging,
    val source: ListTagItemSource,
)
