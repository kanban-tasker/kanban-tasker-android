@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@Composable
internal fun BoardCatalogControls(
    state: BoardCatalogState?,
    actions: BoardsActions,
) {
    if (state == null) return
    if (!state.anchorMissing && !state.refreshRequired) return
    Column(Modifier.padding(horizontal = 16.dp)) {
        if (state.anchorMissing) {
            TextButton(onClick = actions.startOfList, enabled = !state.loading) { Text("Back to beginning") }
        }
        if (state.refreshRequired) {
            TextButton(onClick = actions.refresh, enabled = !state.loading) { RecoveryActionLabel("Retry") }
        }
    }
}
