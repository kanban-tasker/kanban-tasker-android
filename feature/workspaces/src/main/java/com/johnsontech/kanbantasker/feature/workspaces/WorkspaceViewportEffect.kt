@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.workspaces

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceActions
import com.johnsontech.kanbantasker.core.ui.WorkspaceChoiceViewportEffect

@Composable
internal fun WorkspaceViewportEffect(
    state: WorkspaceCatalogState,
    list: LazyListState,
    actions: WorkspaceActions,
    enabled: Boolean,
) {
    WorkspaceChoiceViewportEffect(
        list,
        state.window,
        WorkspaceChoiceActions(loadMore = actions.loadMore, loadEarlier = actions.loadEarlier, observe = actions.observe),
        enabled,
        headerCount = 2,
    )
}
