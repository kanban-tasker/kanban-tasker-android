@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.model.normalizeDescriptionLines

@Composable
fun DescriptionPreviewSettings() {
    val preferences = LocalTaskDisplayPreferences.current
    val actions = LocalTaskDisplayActions.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Task display", style = MaterialTheme.typography.titleMedium)
        Text("Customize task cards and page views. These choices stay on this device.", style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Board", Modifier.weight(1f))
            BoardTaskDisplayMenu()
        }
        AgendaDisplayPage.entries.forEach { page ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(page.name.lowercase().replaceFirstChar(Char::uppercase), Modifier.weight(1f))
                AgendaDisplayMenu(page)
            }
        }
        Text("Description preview", style = MaterialTheme.typography.titleSmall)
        Text(
            "Choose 1–10 lines. Open a task to read its full description. Compact views hide descriptions.",
            style = MaterialTheme.typography.bodyMedium,
        )
        DescriptionLineInput("Board card lines", preferences.boardDescriptionLines) { actions.setLines(true, it) }
        DescriptionLineInput("Detailed agenda lines", preferences.agendaDescriptionLines) { actions.setLines(false, it) }
    }
}

@Composable
private fun DescriptionLineInput(
    label: String,
    value: Int,
    onChange: (Int) -> Unit,
) {
    var draft by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        leadingIcon = {
            IconButton(
                onClick = { onChange(value - 1) },
                enabled = value > 1,
                modifier = Modifier.semantics { contentDescription = "Decrease ${label.lowercase()}" },
            ) { Text("−") }
        },
        value = draft,
        onValueChange = { text ->
            draft = text
            text.toIntOrNull()?.takeIf { it in 1..10 }?.let(onChange)
        },
        modifier =
            Modifier.fillMaxWidth().onFocusChanged {
                if (!it.isFocused) {
                    val normalized = normalizeDescriptionLines(draft.toIntOrNull() ?: value)
                    draft = normalized.toString()
                    if (normalized != value) onChange(normalized)
                }
            },
        label = { Text(label) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(textAlign = TextAlign.Center),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        trailingIcon = {
            IconButton(
                onClick = { onChange(value + 1) },
                enabled = value < 10,
                modifier = Modifier.semantics { contentDescription = "Increase ${label.lowercase()}" },
            ) { Text("+") }
        },
    )
}
