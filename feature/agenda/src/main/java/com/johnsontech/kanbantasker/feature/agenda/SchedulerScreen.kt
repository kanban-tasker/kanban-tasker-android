@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.ui.ErrorState
import com.johnsontech.kanbantasker.core.ui.LoadingState
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulerScreen(
    state: SchedulerUiState,
    actions: SchedulerActions,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    onCreateSlot: (SchedulerSlotTarget) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Scheduler") },
            navigationIcon = {
                if (onBack != null) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back") }
                }
            },
            actions = {
                SchedulerFilterButton(state.filters.activeCount, actions.openFilters)
                IconButton(onClick = actions.refresh, enabled = !state.loading) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Refresh scheduler")
                }
            },
        )
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SchedulerContent(state, actions, onOpenTask, onCreateSlot)
        }
    }
}

@Composable
private fun SchedulerFilterButton(
    activeCount: Int,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier =
            Modifier.semantics {
                if (activeCount > 0) stateDescription = if (activeCount == 1) "1 active filter" else "$activeCount active filters"
            },
    ) {
        BadgedBox(badge = {
            if (activeCount > 0) Badge(Modifier.clearAndSetSemantics {}) { Text(activeCount.toString()) }
        }) {
            Icon(Icons.Outlined.FilterList, contentDescription = "Filter schedule")
        }
    }
}

@Composable
internal fun SchedulerContent(
    state: SchedulerUiState,
    actions: SchedulerActions,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    onCreateSlot: (SchedulerSlotTarget) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        PeriodHeader(
            label = schedulerPeriodLabel(state),
            onPrevious = { actions.movePeriod(-1) },
            onNext = { actions.movePeriod(1) },
        )
        SchedulerViewControls(state, actions)
        SchedulerPageStatus(state, actions)
        when {
            state.pagedContent?.preparation != null -> Unit
            state.loading && state.agenda == null -> LoadingState("Loading schedule")
            state.error != null && state.agenda == null -> ErrorState(state.error, actions.refresh)
            state.mode == SchedulerMode.MONTH ->
                ScheduleMonth(
                    state = state,
                    onSelectDate = actions.selectDate,
                    onOpenTask = onOpenTask,
                )
            else ->
                ScheduleTimeline(
                    state = state,
                    onOpenTask = onOpenTask,
                    onCreateSlot = onCreateSlot,
                )
        }
    }
    if (state.filterSheetOpen) {
        SchedulerFilterSheet(state = state, actions = actions)
    }
}

@Composable
private fun SchedulerPageStatus(
    state: SchedulerUiState,
    actions: SchedulerActions,
) {
    if (state.error != null && state.agenda != null) {
        Text(
            text = state.error,
            modifier = Modifier.padding(horizontal = 12.dp),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val content = state.pagedContent ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (content.preparation != null) {
            Text("Preparing complete schedule… ${content.preparation.processedTaskCount} tasks checked.")
            if (!state.loading) TextButton(onClick = actions.refresh) { RecoveryActionLabel("Check preparation status") }
        }
        SchedulerPageProgress(state, content, actions)
        if (content.invalidated || state.error != null) TextButton(onClick = actions.refresh) { RecoveryActionLabel("Refresh schedule") }
    }
}

@Composable
private fun SchedulerPageProgress(
    state: SchedulerUiState,
    content: SchedulerPagedContent,
    actions: SchedulerActions,
) {
    content.page?.let { page ->
        Text(
            if (page.totalCount == 0) {
                "No scheduled tasks in this period."
            } else {
                "${page.items.size} of ${page.totalCount ?: "\u2026"} occurrences"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        if (page.nextCursor != null && !content.invalidated) {
            TextButton(onClick = actions.loadMore, enabled = !state.loading && !content.loadingMore) {
                Text(if (content.loadingMore) "Loading…" else "Load more occurrences")
            }
        }
    }
}

private fun schedulerPeriodLabel(state: SchedulerUiState): String =
    when (state.mode) {
        SchedulerMode.DAY -> state.selectedDate.format(DateTimeFormatter.ofPattern("EEEE, MMMM d"))
        SchedulerMode.MONTH -> YearMonth.from(state.selectedDate).format(DateTimeFormatter.ofPattern("MMMM yyyy"))
        SchedulerMode.WEEK, SchedulerMode.WORK_WEEK -> {
            val dates =
                SchedulerPresentationPolicy.visibleDates(
                    state.mode,
                    state.selectedDate,
                    CalendarPresentationPolicy.firstDayOfWeek(),
                )
            "${dates.first().format(DateTimeFormatter.ofPattern("MMM d"))} - ${dates.last().format(DateTimeFormatter.ofPattern("MMM d"))}"
        }
    }
