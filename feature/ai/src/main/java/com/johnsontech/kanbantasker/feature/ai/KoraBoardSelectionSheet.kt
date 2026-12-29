@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.ai

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.BoardChoiceContent

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun KoraBoardSelectionSheet(
    state: KoraUiState,
    actions: KoraActions,
) {
    val choices = state.boardChoices ?: return
    ModalBottomSheet(
        onDismissRequest = actions.closeBoardChoices,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
            ListItem(
                headlineContent = { Text("Choose board context") },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                supportingContent = { Text(boardContextLabel(state.selectedBoardId, state.boards)) },
            )
            ListItem(
                headlineContent = { Text("All boards") },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(enabled = !choices.selecting, role = Role.Button) { actions.selectBoard(null) },
            )
            if (choices.selecting) Text("Checking board context...", Modifier.padding(horizontal = 16.dp))
            choices.error?.let { Text("${it.message} Your context and draft are unchanged.", Modifier.padding(16.dp)) }
            BoardChoiceContent(choices.page, actions.boardChoices, enabled = !choices.selecting, select = actions.selectBoard)
        }
    }
}
