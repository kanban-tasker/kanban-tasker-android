package com.johnsontech.kanbantasker.feature.workspaces

import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.WorkspaceArchiveFilter
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoicePaging
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceViewport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

internal class WorkspaceCatalogPaging(
    repository: WorkspaceCatalogRepository,
    scope: CoroutineScope,
    ownerChanged: (CollectionOwner?) -> Unit,
) {
    private val paging = WorkspaceChoicePaging(repository, scope, WorkspaceArchiveFilter.ALL, ownerChanged)
    val state =
        paging.state
            .map { window ->
                WorkspaceCatalogState(
                    items = window.items,
                    query = window.query,
                    loading = window.loading,
                    nextCursor = window.nextCursor,
                    totalCount = window.totalCount,
                    refreshRequired = window.refreshRequired,
                    error = window.error,
                    isAnchoredWindow = window.isAnchoredWindow,
                    anchorMissing = window.anchorMissing,
                    restoreViewport = window.restoreViewport?.let { WorkspaceViewport(it.workspaceId, it.scrollOffset) },
                    restoreGeneration = window.restoreGeneration,
                    hasMore = window.hasMore,
                    hasEarlier = window.hasEarlier,
                    window = window,
                )
            }.stateIn(scope, SharingStarted.Eagerly, WorkspaceCatalogState())

    init {
        paging.open()
    }

    fun search(query: String) = paging.search(query)

    fun refresh() = paging.refresh()

    fun startOfList() = paging.startOfList()

    fun loadMore() = paging.loadMore()

    fun loadEarlier() = paging.loadEarlier()

    fun observe(viewport: WorkspaceChoiceViewport) = paging.observe(viewport)

    fun rememberViewport(viewport: WorkspaceViewport) {
        val current = paging.state.value
        paging.observe(WorkspaceChoiceViewport(viewport.workspaceId, viewport.scrollOffset, current.readerGeneration, current.publication))
    }
}
