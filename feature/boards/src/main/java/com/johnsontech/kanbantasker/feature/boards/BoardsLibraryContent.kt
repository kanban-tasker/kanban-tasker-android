@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowSizePolicy
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowWidthClass

@Composable
internal fun BoardsLibraryContent(
    state: BoardsUiState,
    callbacks: BoardLibraryCallbacks,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val workspaceId = requireNotNull(state.workspaceId)
        when (AdaptiveWindowSizePolicy.widthClass(maxWidth)) {
            AdaptiveWindowWidthClass.COMPACT ->
                CompactBoardList(state.libraryBoards, workspaceId, callbacks, state.catalog)
            AdaptiveWindowWidthClass.MEDIUM ->
                MediumBoardGrid(state.libraryBoards, workspaceId, callbacks, state.catalog)
            AdaptiveWindowWidthClass.EXPANDED ->
                ExpandedBoardListDetail(state, callbacks)
        }
    }
}

@Composable
private fun CompactBoardList(
    boards: List<BoardCatalogItem>,
    workspaceId: Int,
    callbacks: BoardLibraryCallbacks,
    catalog: BoardCatalogState?,
) {
    val list = rememberLazyListState()
    BoardListViewportEffect(catalog, list, callbacks.rememberViewport)
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(boards, key = BoardCatalogItem::id) { board ->
            BoardLibraryCard(
                board = board,
                selected = false,
                actions = boardItemActions(board, workspaceId, callbacks),
            )
        }
        item("board-continuation") { BoardScrollContinuation(catalog, callbacks.loadMore) }
    }
}

@Composable
private fun MediumBoardGrid(
    boards: List<BoardCatalogItem>,
    workspaceId: Int,
    callbacks: BoardLibraryCallbacks,
    catalog: BoardCatalogState?,
) {
    val grid = rememberLazyGridState()
    BoardGridViewportEffect(catalog, grid, callbacks.rememberViewport)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(320.dp),
        modifier = Modifier.fillMaxSize(),
        state = grid,
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 96.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(boards, key = BoardCatalogItem::id) { board ->
            BoardLibraryCard(
                board = board,
                selected = false,
                actions = boardItemActions(board, workspaceId, callbacks),
            )
        }
        item("board-continuation", span = { GridItemSpan(maxLineSpan) }) { BoardScrollContinuation(catalog, callbacks.loadMore) }
    }
}

@Composable
private fun ExpandedBoardListDetail(
    state: BoardsUiState,
    callbacks: BoardLibraryCallbacks,
) {
    val boards = state.libraryBoards
    val workspace = state.selectedWorkspace
    val workspaceId = requireNotNull(state.workspaceId)
    val detail = state.detail
    val list = rememberLazyListState()
    BoardListViewportEffect(state.catalog, list, callbacks.rememberViewport)
    var requestedBoardId by rememberSaveable(workspaceId) { mutableStateOf<Int?>(null) }
    val selectedBoard = BoardsLibraryPresentationPolicy.selectedCatalog(boards, requestedBoardId, detail.selection)
    LaunchedEffect(selectedBoard?.id, detail.selection?.id, workspaceId) {
        val selected = selectedBoard ?: return@LaunchedEffect
        requestedBoardId = selected.id
        if (selected.legacyDetails == null && detail.selection?.id != selected.id) {
            callbacks.inspect(selected)
        }
    }
    Row(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Surface(
            modifier = Modifier.width(360.dp).fillMaxHeight(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        ) {
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(boards, key = BoardCatalogItem::id) { board ->
                    BoardLibraryCard(
                        board = board,
                        selected = board.id == selectedBoard?.id,
                        actions =
                            BoardItemActions(
                                open = { requestedBoardId = board.id },
                                edit = { callbacks.edit(board) },
                                archive = { callbacks.archive(board) },
                            ),
                    )
                }
                item("board-continuation") { BoardScrollContinuation(state.catalog, callbacks.loadMore) }
            }
        }
        selectedBoard?.let { board ->
            BoardCatalogDetailContent(board, workspace, detail, callbacks, Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun BoardLibraryCard(
    board: BoardCatalogItem,
    selected: Boolean,
    actions: BoardItemActions,
) {
    Card(
        modifier =
            Modifier
                .fillMaxWidth()
                .semantics { this.selected = selected }
                .clickable(role = Role.Button, onClick = actions.open),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
            ),
    ) {
        Row(Modifier.fillMaxWidth()) {
            BoardCardSummary(board, Modifier.weight(1f))
            BoardCardActionMenu(board, actions)
        }
    }
}

@Composable
internal fun BoardLibraryDetailPane(
    board: Board,
    workspace: Workspace?,
    actions: BoardItemActions,
    modifier: Modifier = Modifier,
) {
    val summary = BoardsLibraryPresentationPolicy.summaryIfAvailable(board)
    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(workspace?.name ?: "Workspace", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(board.name, style = MaterialTheme.typography.headlineMedium)
                Text(
                    board.displayDescription() ?: "No board description yet.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item {
            BoardMetrics(summary)
        }
        item {
            Button(onClick = actions.open, modifier = Modifier.fillMaxWidth()) {
                Text("Open board")
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, modifier = Modifier.padding(start = 8.dp))
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = actions.edit, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Edit, contentDescription = null)
                    Text("Edit", modifier = Modifier.padding(start = 8.dp))
                }
                TextButton(onClick = actions.archive, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.Delete, contentDescription = null)
                    Text("Delete", modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

@Composable
private fun BoardCardSummary(
    board: BoardCatalogItem,
    modifier: Modifier = Modifier,
) {
    val summary = board.legacyDetails?.let(BoardsLibraryPresentationPolicy::summaryIfAvailable)
    Column(
        modifier.padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Outlined.Dashboard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(board.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        board.notesPreview.takeIf(String::isNotBlank)?.let { description ->
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        summary?.let {
            Text(
                taskCountLabel(it.activeTaskCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BoardCardActionMenu(
    board: BoardCatalogItem,
    actions: BoardItemActions,
) {
    var menuVisible by remember(board.id) { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menuVisible = true }) { Icon(Icons.Outlined.MoreVert, "${board.name} actions") }
        DropdownMenu(expanded = menuVisible, onDismissRequest = { menuVisible = false }) {
            DropdownMenuItem(
                text = { Text("Edit") },
                onClick = {
                    menuVisible = false
                    actions.edit()
                },
                leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
            )
            DropdownMenuItem(
                text = { Text("Delete") },
                onClick = {
                    menuVisible = false
                    actions.archive()
                },
                leadingIcon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
            )
        }
    }
}

@Composable
private fun BoardMetrics(summary: BoardLibrarySummary?) {
    if (summary == null) {
        Text(
            "Open this board to view live task counts.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BoardMetric("Active", summary.activeTaskCount, Modifier.weight(1f))
        BoardMetric("High priority", summary.highPriorityTaskCount, Modifier.weight(1f))
        BoardMetric("Archived", summary.archivedTaskCount, Modifier.weight(1f))
    }
}

@Composable
private fun BoardMetric(
    label: String,
    value: Int,
    modifier: Modifier = Modifier,
) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value.toString(), style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun Board.displayDescription(): String? = (description ?: notes)?.takeIf(String::isNotBlank)

private fun taskCountLabel(count: Int): String = if (count == 1) "1 active task" else "$count active tasks"

internal fun boardItemActions(
    board: BoardCatalogItem,
    workspaceId: Int,
    callbacks: BoardLibraryCallbacks,
) = BoardItemActions(
    open = { callbacks.openBoard(workspaceId, board.id) },
    edit = { callbacks.edit(board) },
    archive = { callbacks.archive(board) },
)
