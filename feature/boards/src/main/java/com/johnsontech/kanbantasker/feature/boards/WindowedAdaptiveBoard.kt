@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun WindowedAdaptiveBoard(
    state: BoardUiState,
    actions: BoardContentActions,
    navigation: BoardNavigationActions,
    columnActions: BoardColumnActions,
    onMoveSheet: (BoardTaskSummary) -> Unit,
) {
    val headers = state.read.headers
    if (headers.items.isEmpty()) {
        WindowedBoardEmpty(headers, actions, columnActions)
        return
    }
    val columns = headers.items.filter { state.selectedColumnId == null || it.column.id == state.selectedColumnId }
    val savedLayouts = rememberSaveableStateHolder()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val selectedLayout =
            LocalBoardLayout.current ?: BoardLayoutPolicy.resolve(LocalTaskDisplayPreferences.current.boardLayout, maxWidth)
        savedLayouts.SaveableStateProvider(selectedLayout.name) {
            val viewport = rememberBoardRouteViewportState(state)
            if (selectedLayout == BoardLayout.LIST) {
                WindowedCompactBoard(columns, state, actions, navigation, columnActions, onMoveSheet, viewport)
            } else {
                WindowedWideBoard(columns, state, actions, navigation, columnActions, onMoveSheet, viewport)
            }
        }
    }
}

@Composable
private fun WindowedBoardEmpty(
    headers: BoardHeaderWindowState,
    actions: BoardContentActions,
    columnActions: BoardColumnActions,
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                headers.error != null -> "Columns could not load."
                !headers.loaded -> "Loading columns…"
                else -> "No columns yet"
            },
            style = MaterialTheme.typography.titleLarge,
        )
        if (headers.loaded || headers.error != null) {
            Button(onClick = if (headers.error != null) actions.refresh else columnActions.showManager) {
                if (headers.error != null) RecoveryActionLabel("Try again") else Text("Add your first column")
            }
        }
    }
}

/** Visibility drives reads; stable real keys let Compose preserve a header during prepend/eviction. */
@Composable
internal fun BoardHeaderViewportEffect(
    list: LazyListState,
    columns: List<BoardColumnSummary>,
    state: BoardUiState,
    actions: BoardReadActions,
    rememberViewport: (Int, Int) -> Unit = { _, _ -> },
) {
    val current by rememberUpdatedState(state)
    val currentColumns by rememberUpdatedState(columns)
    val currentActions by rememberUpdatedState(actions)
    val currentRememberViewport by rememberUpdatedState(rememberViewport)
    val claims = remember(list, state.read.generation, state.read.headers.collectionVersion) { HeaderBoundaryClaims() }
    LaunchedEffect(list, claims) {
        snapshotFlow {
            val rows = list.layoutInfo.visibleItemsInfo
            HeaderLayout(
                rows.mapNotNull { it.key as? Int },
                rows.firstOrNull()?.offset ?: 0,
                rows.firstOrNull()?.index ?: 0,
                rows.lastOrNull()?.index ?: 0,
                current,
                currentColumns,
            )
        }.collect { sample ->
            sample.ids.firstOrNull()?.let { currentRememberViewport(it, (-sample.offset).coerceAtLeast(0)) }
            sample.publishVisibility(currentActions)
            claims.readBoundaries(sample, currentActions)
        }
    }
}

private data class HeaderLayout(
    val ids: List<Int>,
    val offset: Int,
    val first: Int,
    val last: Int,
    val state: BoardUiState,
    val columns: List<BoardColumnSummary>,
) {
    fun publishVisibility(actions: BoardReadActions) {
        val visible = ids.filterNot { it in state.collapsedColumns }.take(BoardTaskWindows.MAX_COLUMNS).toSet()
        actions.visible(visible, state.read.generation)
        ids.firstOrNull()?.let { actions.headerViewport(it, (-offset).coerceAtLeast(0), state.read.generation) }
    }

    fun canRead(): Boolean = state.selectedColumnId == null && state.pendingTaskIds.isEmpty() && headersReady()

    private fun headersReady(): Boolean = state.read.headers.loaded && !state.read.headers.loading && state.read.headers.error == null
}

private class HeaderBoundaryClaims {
    private var previousId: Int? = null
    private var nextId: Int? = null

    fun readBoundaries(
        sample: HeaderLayout,
        actions: BoardReadActions,
    ) {
        if (!sample.canRead()) return
        val headers = sample.state.read.headers
        if (sample.first < 3 &&
            headers.hasEarlier &&
            previous(
                headers.items
                    .firstOrNull()
                    ?.column
                    ?.id,
            )
        ) {
            actions.headers(true, sample.state.read.generation)
        }
        if (sample.last >= sample.columns.size - 3 &&
            headers.hasMore &&
            next(
                headers.items
                    .lastOrNull()
                    ?.column
                    ?.id,
            )
        ) {
            actions.headers(false, sample.state.read.generation)
        }
    }

    fun previous(id: Int?): Boolean = id != null && id != previousId.also { previousId = id }

    fun next(id: Int?): Boolean = id != null && id != nextId.also { nextId = id }
}
