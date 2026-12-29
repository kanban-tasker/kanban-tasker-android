@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage

@Composable
internal fun ConvertListItemDialog(
    editor: ListConversionEditorState,
    boards: List<Board>,
    actions: ConvertListItemDialogActions,
) {
    AlertDialog(
        onDismissRequest = { if (!editor.saving) actions.dismiss() },
        title = { Text("Convert to task") },
        text = { ConversionDialogContent(editor, boards, actions) },
        confirmButton = {
            TextButton(
                onClick = actions.convert,
                enabled = editor.canSubmit,
            ) { Text("Convert") }
        },
        dismissButton = { TextButton(onClick = actions.dismiss, enabled = !editor.saving) { Text("Cancel") } },
    )
}

@Composable
private fun ConversionDialogContent(
    editor: ListConversionEditorState,
    boards: List<Board>,
    actions: ConvertListItemDialogActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Choose the destination board and column for ${editor.itemTitle}.")
        ConversionBoardSelector(editor, boards, actions.selectBoard)
        ConversionColumnSelector(editor, actions.selectColumn)
        ConversionStatus(editor, actions)
    }
}

@Composable
private fun ConversionBoardSelector(
    editor: ListConversionEditorState,
    boards: List<Board>,
    selectBoard: (Int) -> Unit,
) {
    Text("Board")
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        boards.forEach { board ->
            FilterChip(
                selected = editor.selectedBoardId == board.id,
                onClick = { selectBoard(board.id) },
                label = { Text(board.name) },
                enabled = !editor.saving,
            )
        }
    }
    if (boards.isEmpty()) Text("Create a board before converting this item.")
}

@Composable
private fun ConversionColumnSelector(
    editor: ListConversionEditorState,
    selectColumn: (String) -> Unit,
) {
    if (editor.loadingColumns) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (editor.loadingColumns || editor.selectedBoardId == null) return
    Text("Column")
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        editor.columns.forEach { column ->
            FilterChip(
                selected = editor.selectedColumnName == column.columnName,
                onClick = { selectColumn(column.columnName) },
                label = { Text(column.columnName) },
                enabled = !editor.saving,
            )
        }
    }
    if (editor.columns.isEmpty() && editor.failure == null) {
        Text("Create a column on this board before converting the item.")
    }
}

@Composable
private fun ConversionStatus(
    editor: ListConversionEditorState,
    actions: ConvertListItemDialogActions,
) {
    editor.failure?.let {
        OperationErrorMessage(
            error = it,
            actions = OperationErrorActions(retry = actions.retry, viewPlans = actions.viewPlans),
        )
    }
    if (editor.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
}

internal data class ConvertListItemDialogActions(
    val dismiss: () -> Unit,
    val viewPlans: () -> Unit,
    val selectBoard: (Int) -> Unit,
    val selectColumn: (String) -> Unit,
    val convert: () -> Unit,
    val retry: () -> Unit,
)
