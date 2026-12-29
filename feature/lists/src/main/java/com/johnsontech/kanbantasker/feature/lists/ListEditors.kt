@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.lists

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.core.ui.KanbanColorPickerField
import com.johnsontech.kanbantasker.core.ui.OperationErrorActions
import com.johnsontech.kanbantasker.core.ui.OperationErrorMessage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ListEditorDialog(
    editor: ListEditorState,
    actions: ListEditorDialogActions,
) {
    val draft = editor.draft
    ListFormDialog(
        title = if (draft.id == 0) "Create list" else "Edit list",
        onSave = actions.save.takeIf { editor.canSave },
        onDismiss = actions.dismiss.takeUnless { editor.submitting },
    ) {
        OutlinedTextField(
            draft.name,
            { actions.changeDraft(draft.copy(name = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Name") },
            singleLine = true,
            enabled = editor.canEdit,
        )
        OutlinedTextField(
            draft.notes.orEmpty(),
            { actions.changeDraft(draft.copy(notes = it.ifBlank { null })) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Notes") },
            minLines = 2,
            maxLines = 5,
            enabled = editor.canEdit,
        )
        KanbanColorPickerField(
            label = "List accent",
            colorHex = draft.colorHex,
            onColorSelected = { actions.changeDraft(draft.copy(colorHex = it)) },
            enabled = editor.canEdit,
        )
        if (editor.uncertainCreate &&
            !editor.submitting
        ) {
            Text("Creation could not be confirmed. Close this draft and refresh lists before creating again.")
        }
        editor.failure?.takeUnless { editor.uncertainCreate }?.let {
            OperationErrorMessage(
                error = it,
                actions =
                    OperationErrorActions(
                        retry = actions.retry,
                        viewPlans = actions.viewPlans,
                    ),
            )
            TextButton(onClick = actions.dismissFailure) { Text("Dismiss notice") }
        }
        if (editor.submitting) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListItemEditorDialog(
    editor: ListItemEditorState,
    actions: ListItemEditorDialogActions,
) {
    var chooseDate by rememberSaveable(editor.workspaceId, editor.draft.listId, editor.draft.id) { mutableStateOf(false) }
    val draft = editor.draft
    ListFormDialog(
        title = if (draft.id == 0) "Add item" else "Edit item",
        onSave = actions.save.takeIf { editor.canSave },
        onDismiss = actions.dismiss.takeUnless { editor.submitting },
    ) {
        ListItemEditorFields(
            draft = draft,
            enabled = editor.canEdit,
            onDraftChange = actions.changeDraft,
            onChooseDate = { chooseDate = true },
        )
        if (editor.uncertainCreate &&
            !editor.submitting
        ) {
            Text("Creation could not be confirmed. Close this draft and refresh the list before adding again.")
        }
        editor.failure?.takeUnless { editor.uncertainCreate }?.let {
            OperationErrorMessage(
                error = it,
                actions =
                    OperationErrorActions(
                        retry = actions.retry,
                        viewPlans = actions.viewPlans,
                    ),
            )
            TextButton(onClick = actions.dismissFailure) { Text("Dismiss notice") }
        }
        if (editor.submitting) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (chooseDate) {
        ListItemDatePickerDialog(
            initialDueAt = draft.dueAt,
            onDismiss = { chooseDate = false },
            onSelect = {
                actions.changeDraft(draft.copy(dueAt = it))
                chooseDate = false
            },
        )
    }
}

@Composable
private fun ListFormDialog(
    title: String,
    onSave: (() -> Unit)?,
    onDismiss: (() -> Unit)?,
    fields: @Composable () -> Unit,
) {
    AlertDialog(
        modifier = Modifier.safeDrawingPadding().widthIn(max = 480.dp).fillMaxWidth(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        onDismissRequest = { onDismiss?.invoke() },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fields()
            }
        },
        confirmButton = { TextButton(onClick = { onSave?.invoke() }, enabled = onSave != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = { onDismiss?.invoke() }, enabled = onDismiss != null) { Text("Cancel") } },
    )
}

@Composable
private fun ListItemEditorFields(
    draft: TaskListItemDraft,
    enabled: Boolean,
    onDraftChange: (TaskListItemDraft) -> Unit,
    onChooseDate: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            draft.title,
            { onDraftChange(draft.copy(title = it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Title") },
            singleLine = true,
            enabled = enabled,
        )
        OutlinedTextField(
            draft.notes.orEmpty(),
            { onDraftChange(draft.copy(notes = it.ifBlank { null })) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Notes") },
            minLines = 2,
            maxLines = 5,
            enabled = enabled,
        )
        OutlinedTextField(
            draft.tags.orEmpty(),
            { onDraftChange(draft.copy(tags = it.ifBlank { null })) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Tags, comma separated") },
            enabled = enabled,
        )
        DueDateSelector(
            dueAt = draft.dueAt,
            onChooseDate = onChooseDate,
            onClearDate = { onDraftChange(draft.copy(dueAt = null)) },
            enabled = enabled,
        )
        RecurrenceSelector(draft.recurrenceKind, enabled) { onDraftChange(draft.copy(recurrenceKind = it)) }
        if (!draft.recurrenceKind.equals("None", true)) {
            OutlinedTextField(
                draft.recurrenceInterval.toString(),
                { value -> onDraftChange(draft.copy(recurrenceInterval = value.filter(Char::isDigit).toIntOrNull() ?: 1)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Repeat interval") },
                singleLine = true,
                enabled = enabled,
            )
        }
    }
}

@Composable
private fun DueDateSelector(
    dueAt: InstantValue?,
    onChooseDate: () -> Unit,
    onClearDate: () -> Unit,
    enabled: Boolean,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onChooseDate, enabled = enabled) { Text(dueDateLabel(dueAt)) }
        if (dueAt != null) TextButton(onClick = onClearDate, enabled = enabled) { Text("Clear") }
    }
}

@Composable
private fun RecurrenceSelector(
    recurrence: String,
    enabled: Boolean,
    onSelect: (String) -> Unit,
) {
    Text("Repeat", style = MaterialTheme.typography.labelLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("None", "Daily", "Weekly", "Monthly").forEach { value ->
            FilterChip(recurrence.equals(value, true), { onSelect(value) }, { Text(value) }, enabled = enabled)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListItemDatePickerDialog(
    initialDueAt: InstantValue?,
    onDismiss: () -> Unit,
    onSelect: (InstantValue?) -> Unit,
) {
    val selectedDay = initialDueAt?.value?.atZone(ZoneId.systemDefault())?.toLocalDate()
    val utcMidnight = selectedDay?.atStartOfDay(ZoneId.of("UTC"))?.toInstant()?.toEpochMilli()
    val picker = rememberDatePickerState(initialSelectedDateMillis = utcMidnight)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onSelect(selectedDueDate(picker.selectedDateMillis)) }) { Text("Set") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(picker) }
}

private fun dueDateLabel(dueAt: InstantValue?): String =
    dueAt
        ?.value
        ?.atZone(ZoneId.systemDefault())
        ?.toLocalDate()
        ?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        ?.let { "Due $it" }
        ?: "Set due date"

private fun selectedDueDate(millis: Long?): InstantValue? =
    millis?.let {
        val localDate = Instant.ofEpochMilli(it).atZone(ZoneId.of("UTC")).toLocalDate()
        InstantValue(localDate.atStartOfDay(ZoneId.systemDefault()).toInstant())
    }

internal data class ListEditorDialogActions(
    val changeDraft: (TaskListDraft) -> Unit,
    val dismiss: () -> Unit,
    val dismissFailure: () -> Unit,
    val viewPlans: () -> Unit,
    val save: () -> Unit,
    val retry: () -> Unit,
)

internal data class ListItemEditorDialogActions(
    val changeDraft: (TaskListItemDraft) -> Unit,
    val dismiss: () -> Unit,
    val dismissFailure: () -> Unit,
    val viewPlans: () -> Unit,
    val save: () -> Unit,
    val retry: () -> Unit,
)
