@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.BoardLayout
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayActions
import com.johnsontech.kanbantasker.core.ui.LocalTaskDisplayPreferences

@Composable
internal fun BoardDisplayOptionsMenu(layout: BoardLayout) {
    var expanded by remember { mutableStateOf(false) }
    val detailed = LocalTaskDisplayPreferences.current.boardDetailed
    val actions = LocalTaskDisplayActions.current
    IconButton(
        onClick = { expanded = true },
        modifier = Modifier.semantics { stateDescription = "${layout.label}, ${if (detailed) "Detailed" else "Compact"}" },
    ) { Icon(Icons.Outlined.Tune, "Board display options") }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DisplaySectionLabel("Layout")
        BoardLayout.entries.forEach { option ->
            DisplayOption(option.label, option == layout) {
                actions.setBoardLayout(option)
                expanded = false
            }
        }
        HorizontalDivider()
        DisplaySectionLabel("Task details")
        DisplayOption("Compact", !detailed) {
            actions.setBoardDetailed(false)
            expanded = false
        }
        DisplayOption("Detailed", detailed) {
            actions.setBoardDetailed(true)
            expanded = false
        }
    }
}

private val BoardLayout.label: String get() = if (this == BoardLayout.LIST) "List" else "Board"

@Composable
private fun DisplaySectionLabel(label: String) {
    Text(label, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun DisplayOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        modifier = Modifier.semantics { this.selected = selected },
        text = { Text(label) },
        leadingIcon = { RadioButton(selected = selected, onClick = null) },
        onClick = onClick,
    )
}
