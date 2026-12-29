@file:Suppress("FunctionNaming")

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import com.johnsontech.kanbantasker.core.ui.ScrollPageContinuation
import com.johnsontech.kanbantasker.core.ui.TaskCardContextVariant
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions

@Composable
internal fun TodayDashboard(
    state: TodayUiState,
    actions: TodayActions,
) {
    val presentation = state.presentation
    val list = key(state.todayOwner, state.pagedContent?.query, state.focus) { rememberLazyListState() }
    TodayViewportEffect(list, state, actions)
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("today-task-list"),
        contentPadding = PaddingValues(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("today-hero") { TodayHero(actions.quickTask.request) }
        item("workspace-context") { TodayWorkspaceContext(state, actions.workspace.openSelector) }
        item("metrics") { TodayMetricsGrid(presentation.metrics) }
        item("focus") { TodayFocusChips(state.focus, actions.setFocus) }
        if (presentation.isEmpty) {
            item("empty") { TodayEmpty(state.focus) }
        } else {
            presentation.sections.forEach { section ->
                todaySection(section, actions, state.readerGeneration, !state.refreshing && !state.loading)
            }
        }
        item("bottom-space") {
            androidx.compose.foundation.layout
                .Spacer(Modifier.padding(bottom = 20.dp))
        }
    }
}

private fun LazyListScope.todaySection(
    section: TodaySection,
    actions: TodayActions,
    readerGeneration: Long,
    continuationEnabled: Boolean,
) {
    item("section-${section.kind}") {
        Text(
            "${section.title} · ${section.totalCount}",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    todayPrevious(section, actions, continuationEnabled)
    when (section) {
        is TodaySection.Tasks -> taskItems(section, actions.openTask)
        is TodaySection.ListItems -> listItems(section, actions.openLists)
    }
    if (section.totalCount > SECTION_PREVIEW_LIMIT || section.expanded) {
        item("section-toggle-${section.kind}") {
            TextButton(onClick = { actions.toggleSection(section.kind) }) {
                Text(section.expansionLabel())
            }
        }
    }
    if (section is TodaySection.Tasks && section.expanded) todayContinuation(section, actions, readerGeneration, continuationEnabled)
}

private fun LazyListScope.todayPrevious(
    section: TodaySection,
    actions: TodayActions,
    enabled: Boolean,
) {
    if (section !is TodaySection.Tasks || !section.expanded || !section.hasEarlier) return
    item("previous-${section.kind}") {
        TextButton(
            onClick = { actions.loadPrevious(section.kind) },
            enabled = enabled && !section.loading && section.error == null && !section.invalidated,
        ) { Text("Previous tasks") }
    }
}

private fun TodaySection.expansionLabel(): String =
    when {
        expanded -> "Show fewer"
        this is TodaySection.Tasks && paged -> "Show more"
        else -> "Show all $totalCount"
    }

private fun LazyListScope.todayContinuation(
    section: TodaySection.Tasks,
    actions: TodayActions,
    readerGeneration: Long,
    continuationEnabled: Boolean,
) {
    if (section.invalidated) {
        item("refresh-${section.kind}") { TextButton(onClick = actions.refresh) { RecoveryActionLabel("Today changed — refresh") } }
    } else if (section.hasMore) {
        item("more-${section.kind}") {
            Column {
                ScrollPageContinuation(
                    "$readerGeneration:${section.kind}:${section.values.lastOrNull()?.id}",
                    continuationEnabled && section.error == null,
                    section.loading,
                    { actions.loadMore(section.kind) },
                )
                section.error?.let {
                    Text(it.message, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = actions.refresh, enabled = !section.loading) { RecoveryActionLabel("Retry") }
                }
            }
        }
    }
}

private fun LazyListScope.taskItems(
    section: TodaySection.Tasks,
    onOpenTask: (Int) -> Unit,
) {
    items(
        count = section.values.size,
        key = { index -> section.values[index].stableAgendaKey(section.kind) },
    ) { index ->
        val task = section.values[index]
        TaskSummaryCard(
            task = task,
            modifier = Modifier.testTag("today-task-${section.kind}-${task.id}"),
            actions = TaskSummaryCardActions(open = { onOpenTask(task.id) }),
            options =
                TaskSummaryCardOptions(
                    variant = TaskCardContextVariant.AGENDA,
                    useCatalogTagColors = false,
                ),
        )
    }
}

private fun LazyListScope.listItems(
    section: TodaySection.ListItems,
    onOpenLists: () -> Unit,
) {
    items(
        count = section.values.size,
        key = { index ->
            val value = section.values[index]
            "list-${value.workspaceId}-${value.id}"
        },
    ) { index ->
        val value = section.values[index]
        Card(
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpenLists),
        ) {
            ListItem(
                headlineContent = { Text(value.title) },
                supportingContent = {
                    Text(listOfNotNull(value.listName, value.workspaceName).joinToString(" · "))
                },
            )
        }
    }
}

@Composable
private fun TodayEmpty(focus: TodayFocus) {
    val message =
        if (focus == TodayFocus.ALL) {
            "Nothing needs your attention in this workspace scope."
        } else {
            "No items match ${focus.label.lowercase()}."
        }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Outlined.Inbox, contentDescription = null)
        Text("You're clear here", style = MaterialTheme.typography.titleMedium)
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

internal fun KanbanTask.stableAgendaKey(kind: TodaySectionKind): String = "task-$kind-$workspaceId-$boardId-$id"
