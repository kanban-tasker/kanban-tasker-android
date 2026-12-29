@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.runtime.Composable
import com.johnsontech.kanbantasker.core.ui.ScrollPageContinuation

@Composable
internal fun BoardScrollContinuation(
    catalog: BoardCatalogState?,
    loadMore: () -> Unit,
) {
    catalog ?: return
    ScrollPageContinuation(
        "${catalog.workspaceId}:${catalog.query}:${catalog.readerGeneration}:${catalog.nextCursor}",
        catalog.nextCursor != null && catalog.error == null && !catalog.refreshRequired,
        catalog.loading,
        loadMore,
    )
}
