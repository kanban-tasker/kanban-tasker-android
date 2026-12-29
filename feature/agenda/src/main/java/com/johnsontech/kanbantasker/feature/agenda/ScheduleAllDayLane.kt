@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
internal fun ScheduleAllDayLane(
    date: LocalDate,
    occurrences: List<ScheduleOccurrence>,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    height: Dp,
) {
    var showAll by remember(date) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().height(height).padding(horizontal = 2.dp)) {
        if (occurrences.isEmpty()) {
            Text("All day", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            TextButton(
                onClick = { showAll = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("scheduler-all-day-$date"),
            ) {
                Text("All day · ${occurrences.size}", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                occurrences.first().title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
    if (showAll) {
        AllDayTasksDialog(date, occurrences, onDismiss = { showAll = false }) { target ->
            showAll = false
            onOpenTask(target)
        }
    }
}

@Composable
private fun AllDayTasksDialog(
    date: LocalDate,
    occurrences: List<ScheduleOccurrence>,
    onDismiss: () -> Unit,
    onOpenTask: (AgendaTaskTarget) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("All-day tasks · ${date.format(DateTimeFormatter.ofPattern("MMM d"))}") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp).testTag("scheduler-all-day-list")) {
                items(occurrences) { occurrence ->
                    TextButton(
                        onClick = { onOpenTask(AgendaTaskTarget(occurrence.workspaceId, occurrence.boardId, occurrence.taskId)) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            Text(occurrence.title, style = MaterialTheme.typography.bodyLarge)
                            Text("${occurrence.boardName} · ${occurrence.columnName}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
