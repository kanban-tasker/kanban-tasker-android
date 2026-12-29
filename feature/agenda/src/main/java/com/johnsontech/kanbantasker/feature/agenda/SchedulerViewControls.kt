@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

@Composable
internal fun SchedulerViewControls(
    state: SchedulerUiState,
    actions: SchedulerActions,
) {
    val textScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        val wide = maxWidth >= 600.dp * textScale
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (wide) {
                SingleChoiceSegmentedButtonRow(Modifier.width(376.dp * textScale)) {
                    SchedulerMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = state.mode == mode,
                            onClick = { actions.setMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, SchedulerMode.entries.size),
                            label = { Text(mode.label) },
                            icon = {},
                        )
                    }
                }
            } else {
                SchedulerMenu("Date range", state.mode, SchedulerMode.entries, { it.label }, actions.setMode)
            }
            SchedulerMenu(
                "Workspace scope",
                state.allWorkspaces,
                listOf(false, true),
                { if (it) "All workspaces" else "Current workspace" },
                actions.setAllWorkspaces,
            )
        }
    }
}

@Composable
private fun <T> SchedulerMenu(
    name: String,
    value: T,
    options: List<T>,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            modifier =
                Modifier.semantics {
                    contentDescription = name
                    stateDescription = label(value)
                },
        ) {
            Text(label(value))
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    modifier = Modifier.semantics { selected = value == option },
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

private val SchedulerMode.label: String
    get() =
        when (this) {
            SchedulerMode.DAY -> "Day"
            SchedulerMode.WEEK -> "Week"
            SchedulerMode.WORK_WEEK -> "Work week"
            SchedulerMode.MONTH -> "Month"
        }
