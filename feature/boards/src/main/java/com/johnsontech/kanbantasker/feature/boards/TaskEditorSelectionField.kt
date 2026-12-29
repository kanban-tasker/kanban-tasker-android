@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.KanbanModalSheet

@Composable
internal fun <T> TaskEditorSelectionField(
    presentation: TaskEditorSelectionPresentation<T>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SelectionFieldButton(presentation, onOpen = { expanded = true }, modifier)
    if (expanded) {
        SelectionSheet(
            presentation = presentation,
            onDismiss = { expanded = false },
            onSelect = onSelect,
        )
    }
}

@Composable
private fun <T> SelectionFieldButton(
    presentation: TaskEditorSelectionPresentation<T>,
    onOpen: () -> Unit,
    modifier: Modifier,
) = Column(modifier) {
    OutlinedButton(
        onClick = onOpen,
        enabled = presentation.enabled,
        border = errorBorder(presentation.isError),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics { stateDescription = presentation.selectedText },
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(presentation.label, style = MaterialTheme.typography.labelSmall)
                Text(presentation.selectedText, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ExpandMore, contentDescription = null)
        }
    }
    presentation.supportingText?.let { message ->
        Text(
            text = message,
            color =
                if (presentation.isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp),
        )
    }
}

@Composable
private fun <T> SelectionSheet(
    presentation: TaskEditorSelectionPresentation<T>,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) = KanbanModalSheet(
    title = "Select ${presentation.label}",
    supportingText = "Current selection: ${presentation.selectedText}",
    onDismissRequest = onDismiss,
) {
    LazyColumn(
        modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
    ) {
        itemsIndexed(presentation.options) { index, option ->
            SelectionRow(
                option = option,
                selected = option.label == presentation.selectedText,
                onSelect = {
                    onDismiss()
                    onSelect(option.value)
                },
            )
            if (index < presentation.options.lastIndex) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }
    }
}

@Composable
private fun <T> SelectionRow(
    option: EditorSelectionOption<T>,
    selected: Boolean,
    onSelect: () -> Unit,
) = ListItem(
    headlineContent = { Text(option.label) },
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    trailingContent = {
        if (selected) {
            Icon(Icons.Outlined.Check, contentDescription = "Selected")
        }
    },
    modifier = Modifier.clickable(enabled = option.enabled, onClick = onSelect),
)

@Composable
private fun errorBorder(isError: Boolean): BorderStroke =
    BorderStroke(
        1.dp,
        if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
    )
