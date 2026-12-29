@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.AdaptiveWindowSizePolicy

@Composable
internal fun TodayHero(onQuickTask: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text("Your day at a glance", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Focus on what needs attention and keep the next work visible.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(onClick = onQuickTask) {
            Icon(Icons.Outlined.Add, contentDescription = null)
            Text("Task", Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
internal fun TodayWorkspaceContext(
    state: TodayUiState,
    onClick: () -> Unit,
) {
    val selectedName = state.selectedWorkspace?.name ?: "Choose a workspace"
    val headline = if (state.allWorkspaces) "All workspaces" else selectedName
    val supporting =
        if (state.allWorkspaces) {
            "Agenda scope only · Current workspace remains $selectedName"
        } else {
            "Current workspace"
        }
    AgendaWorkspaceContextCard(headline = headline, supporting = supporting, onClick = onClick)
}

@Composable
internal fun TodayMetricsGrid(metrics: TodayMetrics) {
    val values =
        listOf(
            "Today" to metrics.today,
            "Overdue" to metrics.overdue,
            "High priority" to metrics.highPriority,
            "Upcoming" to metrics.upcoming,
        )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = TodayLayoutPolicy.metricColumns(AdaptiveWindowSizePolicy.widthClass(maxWidth))
        if (columns == values.size) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                values.forEach { (label, count) -> TodayMetric(label, count, Modifier.weight(1f)) }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                values.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { (label, count) -> TodayMetric(label, count, Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayMetric(
    label: String,
    count: Int,
    modifier: Modifier,
) {
    Surface(modifier = modifier, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(14.dp)) {
            Text(count.toString(), style = MaterialTheme.typography.headlineSmall)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun TodayFocusChips(
    selected: TodayFocus,
    onSelect: (TodayFocus) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TodayFocus.entries.forEach { focus ->
            FilterChip(
                selected = focus == selected,
                onClick = { onSelect(focus) },
                label = { Text(focus.label) },
            )
        }
    }
}
