@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.boards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.Priority
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun DetailsSection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) = EditorSection("Task") {
    OutlinedTextField(
        value = state.title,
        onValueChange = { onAction(TaskEditorAction.ChangeTitle(it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Title") },
        shape = MaterialTheme.shapes.medium,
    )
    OutlinedTextField(
        value = state.description,
        onValueChange = { onAction(TaskEditorAction.ChangeDescription(it)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Description") },
        shape = MaterialTheme.shapes.medium,
        minLines = 4,
    )
}

@Composable
internal fun LocationAndPrioritySection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) = EditorSection("Board location and priority") {
    EditorCatalogButton(
        "Board",
        state.boardOptions
            .firstOrNull()
            ?.name
            .orEmpty(),
        !state.locationBusy,
    ) {
        onAction(TaskEditorAction.Catalog(TaskEditorCatalogAction.Open(TaskEditorCatalogSheet.BOARD)))
    }
    EditorCatalogButton("Column", state.category.ifBlank { "Choose a column" }, state.boardIsValid && !state.locationBusy) {
        onAction(TaskEditorAction.Catalog(TaskEditorCatalogAction.Open(TaskEditorCatalogSheet.CATEGORY)))
    }
    TaskEditorSelectionField(
        presentation =
            TaskEditorSelectionPresentation(
                label = "Priority",
                selectedText = state.priority.wireValue,
                options = Priority.entries.map { EditorSelectionOption(it, it.wireValue) },
            ),
        onSelect = { onAction(TaskEditorAction.SelectPriority(it)) },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun TagsSection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) = EditorSection("Tags") {
    SelectedTaskTags(state, onAction)
}

@Composable
internal fun ScheduleSection(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) = EditorSection("Schedule and recurrence") {
    AllDayDueToggle(state, onAction)
    if (state.dueIsAllDay) {
        DateOnlyField("Due", state.allDayDueDate()) { onAction(TaskEditorAction.ChangeAllDayDueDate(it)) }
        Text(
            "All-day due dates do not include a work block.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    } else {
        DateTimeField("Due date", state.dueAt) { onAction(TaskEditorAction.ChangeDue(it)) }
        Text("The deadline for this task and its due reminder.", style = MaterialTheme.typography.bodySmall)
    }
    ReminderFields(state, onAction)
    if (!state.dueIsAllDay) {
        Text("Work block (optional)", style = MaterialTheme.typography.titleSmall)
        Text(
            "Reserve time in Scheduler. Start and end describe when you plan to work; the due date is the deadline.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        DateTimeField("Work block start", state.startAt) { onAction(TaskEditorAction.ChangeStart(it)) }
        DateTimeField("Work block end", state.endAt) { onAction(TaskEditorAction.ChangeEnd(it)) }
    }
    TaskEditorSelectionField(
        presentation =
            TaskEditorSelectionPresentation(
                label = "Recurrence",
                selectedText = state.recurrenceKind.label,
                options = TaskRecurrenceKind.entries.map { EditorSelectionOption(it, it.label) },
            ),
        onSelect = { onAction(TaskEditorAction.SelectRecurrenceKind(it)) },
        modifier = Modifier.fillMaxWidth(),
    )
    RecurrenceFields(state, onAction)
}

@Composable
private fun AllDayDueToggle(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(state.dueIsAllDay, role = Role.Switch) {
            onAction(TaskEditorAction.ChangeDueAllDay(it))
        },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("All-day due date")
            Text(
                "Keep the selected calendar day in every time zone.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Switch(
            checked = state.dueIsAllDay,
            onCheckedChange = null,
        )
    }
}

@Composable
private fun ReminderFields(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (state.dueAt == null) {
        Text("Add a due date to set a reminder.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    TaskEditorSelectionField(
        presentation =
            TaskEditorSelectionPresentation(
                label = "Due reminder",
                selectedText = state.reminder.option.label,
                options = TaskReminderOption.entries.map { EditorSelectionOption(it, it.label) },
            ),
        onSelect = { onAction(TaskEditorAction.SelectReminder(it)) },
        modifier = Modifier.fillMaxWidth(),
    )
    if (state.reminder.option == TaskReminderOption.CUSTOM) {
        OutlinedTextField(
            value = state.reminder.customMinutes,
            onValueChange = { onAction(TaskEditorAction.ChangeCustomReminderMinutes(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Minutes before due time") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = !state.reminder.isValid,
            supportingText = {
                Text("Enter $MIN_CUSTOM_REMINDER_MINUTES to $MAX_CUSTOM_REMINDER_MINUTES minutes.")
            },
            singleLine = true,
        )
    }
}

@Composable
private fun RecurrenceFields(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    if (state.recurrenceKind == TaskRecurrenceKind.NONE) return
    RecurrenceIntervalField(state, onAction)
    EditorCatalogButton("Recurrence target column", state.recurrenceTargetColumn ?: "Same column", !state.locationBusy) {
        onAction(TaskEditorAction.Catalog(TaskEditorCatalogAction.Open(TaskEditorCatalogSheet.RECURRENCE)))
    }
}

@Composable
private fun RecurrenceIntervalField(
    state: TaskEditorUiState,
    onAction: (TaskEditorAction) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Repeat every", modifier = Modifier.weight(1f))
        OutlinedButton(
            onClick = { onAction(TaskEditorAction.ChangeRecurrenceInterval(state.recurrenceInterval - 1)) },
            enabled = state.recurrenceInterval > 1,
            modifier = Modifier.widthIn(min = 48.dp),
        ) { Icon(Icons.Outlined.Remove, "Decrease recurrence interval") }
        Text(state.recurrenceInterval.toString(), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(
            onClick = { onAction(TaskEditorAction.ChangeRecurrenceInterval(state.recurrenceInterval + 1)) },
            enabled = state.recurrenceInterval < 30,
            modifier = Modifier.widthIn(min = 48.dp),
        ) { Icon(Icons.Outlined.Add, "Increase recurrence interval") }
    }
}

@Composable
private fun DateTimeField(
    label: String,
    value: InstantValue?,
    onChange: (InstantValue?) -> Unit,
) {
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val local = value?.value?.atZone(zone)?.toLocalDateTime()
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = local?.format(DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a")) ?: "Not set",
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { showDateTimePicker(context, local, onChange) },
                modifier = Modifier.semantics { contentDescription = "${if (value == null) "Set" else "Change"} $label" },
            ) {
                Text(if (value == null) "Set" else "Change")
            }
            ClearDateTimeButton(label, value, onChange)
        }
    }
}

@Composable
private fun DateOnlyField(
    label: String,
    value: LocalDate?,
    onChange: (LocalDate?) -> Unit,
) {
    val context = LocalContext.current
    val selected = value ?: LocalDate.now()
    Column {
        Text("$label date", style = MaterialTheme.typography.labelLarge)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                value?.format(DateTimeFormatter.ofPattern("MMM d, yyyy")) ?: "$label not set",
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = { showDateOnlyPicker(context, selected, onChange) },
            ) { Text(if (value == null) "Set $label" else "Change") }
            if (value !=
                null
            ) {
                TextButton(
                    onClick = { onChange(null) },
                    modifier = Modifier.semantics { contentDescription = "Clear $label date" },
                ) { Text("Clear") }
            }
        }
    }
}

@Composable
private fun ClearDateTimeButton(
    label: String,
    value: InstantValue?,
    onChange: (InstantValue?) -> Unit,
) {
    if (value == null) return
    TextButton(onClick = { onChange(null) }, modifier = Modifier.semantics { contentDescription = "Clear $label" }) { Text("Clear") }
}

@Composable
internal fun EditorSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}
