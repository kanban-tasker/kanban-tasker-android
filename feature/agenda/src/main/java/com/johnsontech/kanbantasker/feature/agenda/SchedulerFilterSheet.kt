@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.ScheduleDisplayMode
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SchedulerFilterSheet(
    state: SchedulerUiState,
    actions: SchedulerActions,
) {
    ModalBottomSheet(onDismissRequest = actions.dismissFilters) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Schedule filters", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(
                value = state.draftFilters.query,
                onValueChange = actions.updateQuery,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Search tasks") },
                singleLine = true,
            )
            DisplayModeChoices(state.draftFilters.displayMode, actions.selectDisplayMode)
            BoardChoices(state, actions.selectBoard)
            FacetPaging(state, ScheduleFacetKind.BOARDS, actions)
            TextChoices("Column", state.filterOptions.columns, state.draftFilters.columnName, actions.selectColumn)
            FacetPaging(state, ScheduleFacetKind.COLUMNS, actions)
            TextChoices("Tag", state.filterOptions.tags, state.draftFilters.tag, actions.selectTag)
            FacetPaging(state, ScheduleFacetKind.TAGS, actions)
            TextChoices("Priority", state.filterOptions.priorities, state.draftFilters.priority, actions.selectPriority)
            FacetPaging(state, ScheduleFacetKind.PRIORITIES, actions)
            HorizontalDivider()
            ToggleRow("Include archived", state.draftFilters.includeArchived, actions.setIncludeArchived)
            ToggleRow("Hide completed", state.draftFilters.excludeCompleted, actions.setExcludeCompleted)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = actions.resetFilters) { Text("Reset") }
                TextButton(onClick = actions.dismissFilters) { Text("Cancel") }
                Button(onClick = actions.applyFilters) { Text("Done") }
            }
        }
    }
}

@Composable
private fun DisplayModeChoices(
    selected: ScheduleDisplayMode,
    onSelect: (ScheduleDisplayMode) -> Unit,
) {
    ChoiceHeading("Occurrences")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(ScheduleDisplayMode.entries) { mode ->
            FilterChip(
                selected = selected == mode,
                onClick = { onSelect(mode) },
                label = { Text(mode.label) },
            )
        }
    }
}

@Composable
private fun BoardChoices(
    state: SchedulerUiState,
    onSelect: (Int?) -> Unit,
) {
    ChoiceHeading("Board")
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = state.draftFilters.boardId == null,
                onClick = { onSelect(null) },
                label = { Text("All boards") },
            )
        }
        items(state.filterOptions.boards, key = SchedulerBoardOption::id) { board ->
            FilterChip(
                selected = state.draftFilters.boardId == board.id,
                onClick = { onSelect(board.id) },
                label = { Text(board.name) },
            )
        }
    }
}

@Composable
private fun TextChoices(
    heading: String,
    values: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    if (values.isEmpty() && selected == null) return
    ChoiceHeading(heading)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = selected == null,
                onClick = { onSelect(null) },
                label = { Text("Any") },
            )
        }
        items((values + listOfNotNull(selected)).distinctBy { it.lowercase() }, key = { it.lowercase() }) { value ->
            FilterChip(
                selected = selected.equals(value, ignoreCase = true),
                onClick = { onSelect(value) },
                label = { Text(value) },
            )
        }
    }
}

@Composable
private fun FacetPaging(
    state: SchedulerUiState,
    kind: ScheduleFacetKind,
    actions: SchedulerActions,
) {
    if (state.pagedContent == null) return
    val facet = state.facetPages[kind]
    var query by remember(kind, state.pagedContent.projectionId, facet?.query) { mutableStateOf(facet?.query.orEmpty()) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(500) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Search ${kind.wireValue}") },
            singleLine = true,
        )
        Row {
            TextButton(
                onClick = { actions.searchFacet(kind, query) },
                enabled =
                    facet?.loading != true && state.pagedContent.summary != null,
            ) {
                Text("Search choices")
            }
            if (facet?.page?.nextCursor != null && !facet.invalidated) {
                TextButton(onClick = { actions.loadMoreFacet(kind) }, enabled = !facet.loading) { Text("More ${kind.wireValue}") }
            }
        }
        FacetFeedback(facet, actions)
    }
}

@Composable
private fun FacetFeedback(
    facet: SchedulerFacetState?,
    actions: SchedulerActions,
) {
    if (facet?.loading == true) Text("Loading choices…", style = MaterialTheme.typography.bodySmall)
    facet?.page?.let {
        Text(
            "${it.items.size} of ${it.totalCount ?: "…"} matching choices",
            style = MaterialTheme.typography.bodySmall,
        )
    }
    facet?.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    if (facet?.invalidated == true) TextButton(onClick = actions.refresh) { RecoveryActionLabel("Refresh schedule choices") }
}

@Composable
private fun ChoiceHeading(value: String) {
    Text(value, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun ToggleRow(
    label: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label)
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

private val ScheduleDisplayMode.label: String
    get() =
        when (this) {
            ScheduleDisplayMode.DUE_TASKS -> "Due"
            ScheduleDisplayMode.STARTS -> "Starts"
            ScheduleDisplayMode.WORK_BLOCKS -> "Work blocks"
            ScheduleDisplayMode.ALL -> "All"
        }
