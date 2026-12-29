@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.BoardChoiceContent
import com.johnsontech.kanbantasker.core.ui.ColumnChoiceContent

@Composable
internal fun OwnedListConversionDialog(
    editor: ListConversionEditorState,
    actions: ListConversionActions,
    viewPlans: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!editor.saving) actions.dismiss() },
        title = { Text("Convert to task") },
        text = { OwnedConversionContent(editor, actions, viewPlans) },
        confirmButton = { TextButton(actions.submit, enabled = editor.canSubmit) { Text("Convert") } },
        dismissButton = { TextButton(actions.dismiss, enabled = !editor.saving) { Text("Close") } },
    )
    ConversionDestinationSheet(editor, actions)
}

@Composable
private fun OwnedConversionContent(
    editor: ListConversionEditorState,
    actions: ListConversionActions,
    viewPlans: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Create a task from ${editor.itemTitle}. The source item stays in the list.")
        if (editor.recovery == null && !editor.recoveryBlocked) {
            TextButton(actions.showBoards, enabled = !editor.saving) { Text(editor.boardName ?: "Choose board") }
            TextButton(actions.showColumns, enabled = editor.selectedBoardId != null && !editor.saving) {
                Text(
                    editor.selectedColumnName ?: "Choose column",
                )
            }
        }
        ConversionRecoveryStatus(editor, actions, viewPlans)
    }
}

@Composable
private fun ConversionRecoveryStatus(
    editor: ListConversionEditorState,
    actions: ListConversionActions,
    viewPlans: () -> Unit,
) {
    editor.failure?.let { Text(it.message) }
    if (editor.failure is com.johnsontech.kanbantasker.core.common.AppError.FeatureDenied) {
        if (LocalCommerceVisible.current) TextButton(viewPlans) { Text("View plans") }
    }
    editor.recovery?.let {
        Text(
            "The result is uncertain. Checking will not create another task. Contact support if it cannot be confirmed.",
        )
        TextButton(actions.retry, enabled = !editor.saving) { Text("Check result") }
    }
    if (editor.recoveryBlocked) TextButton(actions.retry, enabled = !editor.saving) { Text("Check recovery") }
    if (editor.saving || editor.loadingColumns) LinearProgressIndicator()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConversionDestinationSheet(
    editor: ListConversionEditorState,
    actions: ListConversionActions,
) {
    if (editor.picker == ListConversionPicker.NONE) return
    ModalBottomSheet(onDismissRequest = actions.hidePicker) {
        Column(Modifier.heightIn(max = 560.dp)) {
            when (editor.picker) {
                ListConversionPicker.BOARD ->
                    editor.boardChoices?.let {
                        BoardChoiceContent(it, actions.boardChoices, enabled = !editor.loadingColumns, select = actions.selectBoard)
                    }
                ListConversionPicker.COLUMN ->
                    editor.columnChoices?.let {
                        ColumnChoiceContent(it, actions.columnChoices, enabled = !editor.loadingColumns, select = actions.selectColumnId)
                    }
                ListConversionPicker.NONE -> Unit
            }
        }
    }
}
