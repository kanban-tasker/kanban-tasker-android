@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage

@Composable
fun AgendaDisplayMenu(page: AgendaDisplayPage) {
    val detailed = page in LocalTaskDisplayPreferences.current.detailedPages
    val actions = LocalTaskDisplayActions.current
    TaskDisplayMenu(detailed) { actions.setDetailed(page, it) }
}

@Composable
fun BoardTaskDisplayMenu() {
    val detailed = LocalTaskDisplayPreferences.current.boardDetailed
    val actions = LocalTaskDisplayActions.current
    TaskDisplayMenu(detailed, actions.setBoardDetailed)
}

@Composable
private fun TaskDisplayMenu(
    detailed: Boolean,
    setDetailed: (Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(
            onClick = { expanded = true },
            modifier =
                Modifier.semantics {
                    contentDescription = "Task display"
                    stateDescription = if (detailed) "Detailed" else "Compact"
                },
        ) {
            Text(if (detailed) "Detailed" else "Compact")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(false, true).forEach { value ->
                DropdownMenuItem(
                    modifier = Modifier.semantics { selected = value == detailed },
                    text = { Text(if (value) "Detailed" else "Compact") },
                    onClick = {
                        setDetailed(value)
                        expanded = false
                    },
                )
            }
        }
    }
}
