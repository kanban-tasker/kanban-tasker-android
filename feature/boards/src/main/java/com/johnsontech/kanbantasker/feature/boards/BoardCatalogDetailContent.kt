@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun BoardCatalogDetailContent(
    board: BoardCatalogItem,
    workspace: Workspace?,
    detail: BoardCatalogDetailState,
    callbacks: BoardLibraryCallbacks,
    modifier: Modifier,
) {
    val complete = board.legacyDetails ?: detail.board?.takeIf { it.id == board.id && it.workspaceId == board.workspaceId }
    if (complete != null) {
        BoardLibraryDetailPane(complete, workspace, boardItemActions(board, board.workspaceId, callbacks), modifier)
    } else {
        Column(modifier.padding(24.dp)) {
            Text(board.name, style = MaterialTheme.typography.headlineMedium)
            Text(detail.error?.message ?: "Loading board details…")
            if (!detail.loading) TextButton(onClick = { callbacks.inspect(board) }) { RecoveryActionLabel("Retry board details") }
        }
    }
}
