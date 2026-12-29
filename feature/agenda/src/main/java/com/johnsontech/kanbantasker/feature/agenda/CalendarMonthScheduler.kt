@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.ui.RecoveryActionLabel
import com.johnsontech.kanbantasker.core.ui.TaskCardContextVariant
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCard
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardActions
import com.johnsontech.kanbantasker.core.ui.TaskSummaryCardOptions
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val MonthCellHeight = 64.dp
private val SelectedDateFormatter = DateTimeFormatter.ofPattern("EEEE, MMMM d")
private val AccessibleDateFormatter = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")

@Composable
internal fun MonthScheduler(
    state: CalendarUiState,
    onSelect: (LocalDate) -> Unit,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    windowActions: CalendarWindowActions = CalendarWindowActions(),
) {
    val tasksByDate =
        remember(state.agenda?.tasks, state.workspaceId) {
            groupCalendarTasksByDate(state.agenda?.tasks.orEmpty(), currentWorkspaceId = state.workspaceId)
        }
    val selectedTasks = tasksByDate[state.selectedDate].orEmpty()
    val counts = state.pagedContent?.summary?.counts ?: tasksByDate.mapValues { it.value.size }
    val list = remember(state.calendarOwner, state.workspaceId, state.selectedDate) { LazyListState() }
    CalendarViewportEffect(list, state, windowActions.rememberViewport, windowActions.previous, windowActions.next)

    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxSize().testTag("calendar-selected-day-list"),
        contentPadding = PaddingValues(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "month-grid-${state.month}") {
            MonthGrid(state = state, counts = counts, onSelect = onSelect)
        }
        item(key = "selected-day-heading") {
            SelectedDayHeading(state.selectedDate, counts[state.selectedDate] ?: 0)
        }
        if (state.loading && state.pagedContent?.date != state.selectedDate) {
            item(key = "selected-day-loading") { Text("Loading tasks for the selected day…") }
        } else if (selectedTasks.isEmpty()) {
            item(key = "selected-day-empty") { SelectedDayEmptyState() }
        } else {
            items(
                selectedTasks,
                key = { task -> calendarRowKey(task, state.workspaceId) },
            ) { task ->
                val target = CalendarPresentationPolicy.target(task, state.workspaceId)
                TaskSummaryCard(
                    task = task,
                    actions = TaskSummaryCardActions(open = { target?.let(onOpenTask) }),
                    options = TaskSummaryCardOptions(variant = TaskCardContextVariant.AGENDA),
                    modifier = Modifier.testTag("calendar-selected-task-${task.id}"),
                )
            }
        }
        item(key = "calendar-page-status") {
            CalendarPageStatus(state, windowActions.next, windowActions.refresh, windowActions.previous)
        }
    }
}

@Composable
private fun MonthGrid(
    state: CalendarUiState,
    counts: Map<LocalDate, Int>,
    onSelect: (LocalDate) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val firstDay = remember(locale) { CalendarPresentationPolicy.firstDayOfWeek(locale) }
    val cells = remember(state.month, firstDay) { SchedulerMath.monthCells(state.month, firstDay) }
    val weekdayLabels = remember(locale) { CalendarPresentationPolicy.weekdayLabels(locale) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            weekdayLabels.forEach { label ->
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        cells.chunked(DAYS_PER_WEEK).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    MonthDayCell(
                        model =
                            MonthDayUiModel(
                                date = date,
                                isCurrentMonth = date.monthValue == state.month.monthValue,
                                isSelected = date == state.selectedDate,
                                isToday = date == state.today,
                                taskCount = counts[date] ?: 0,
                            ),
                        onSelect = onSelect,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CalendarPageStatus(
    state: CalendarUiState,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onLoadPrevious: () -> Unit,
) {
    val content = state.pagedContent ?: return
    Column {
        Text(calendarWindowCount(content))
        if (content.loading) Text("Loading tasks…")
        val enabled = calendarWindowReady(state, content)
        if (content.hasEarlier) TextButton(onClick = onLoadPrevious, enabled = enabled) { Text("Previous tasks") }
        if (content.hasMore) TextButton(onClick = onLoadMore, enabled = enabled) { Text("More tasks") }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (content.invalidated || state.error != null) {
            TextButton(onClick = onRefresh, enabled = !state.loading) { RecoveryActionLabel("Retry") }
        }
    }
}

internal data class CalendarWindowActions(
    val next: () -> Unit = {},
    val refresh: () -> Unit = {},
    val previous: () -> Unit = {},
    val rememberViewport: (Int, Int) -> Unit = { _, _ -> },
)

private fun calendarWindowCount(content: CalendarPagedContent): String {
    val total = content.page.totalCount ?: content.summary.counts[content.date] ?: 0
    return "${content.page.items.size} of $total tasks in this window"
}

internal fun calendarWindowReady(
    state: CalendarUiState,
    content: CalendarPagedContent,
): Boolean = !content.loading && !state.loading && calendarWindowHasNoError(state, content)

private fun calendarWindowHasNoError(
    state: CalendarUiState,
    content: CalendarPagedContent,
): Boolean = !content.invalidated && state.error == null

@Composable
private fun MonthDayCell(
    model: MonthDayUiModel,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    MonthCountDayCell(
        presentation =
            MonthCountDayPresentation(
                date = model.date,
                count = model.taskCount,
                currentMonth = model.isCurrentMonth,
                selected = model.isSelected,
                today = model.isToday,
                contentDescription = monthCellDescription(model.date, model.taskCount, model.isSelected),
            ),
        testTagPrefix = "calendar-month",
        cellHeight = MonthCellHeight,
        onSelect = onSelect,
        modifier = modifier,
    )
}

private data class MonthDayUiModel(
    val date: LocalDate,
    val isCurrentMonth: Boolean,
    val isSelected: Boolean,
    val isToday: Boolean,
    val taskCount: Int,
)

@Composable
private fun SelectedDayHeading(
    date: LocalDate,
    taskCount: Int,
) {
    Column(Modifier.fillMaxWidth().testTag("calendar-selected-day-heading")) {
        Text(date.format(SelectedDateFormatter), style = MaterialTheme.typography.titleMedium)
        Text(
            text = if (taskCount == 1) "1 task due" else "$taskCount tasks due",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SelectedDayEmptyState() {
    Card(
        modifier = Modifier.fillMaxWidth().testTag("calendar-selected-day-empty"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Text(
            text = "No tasks due for this day.",
            modifier = Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

internal fun groupCalendarTasksByDate(
    tasks: List<KanbanTask>,
    zoneId: ZoneId = ZoneId.systemDefault(),
    currentWorkspaceId: Int? = null,
): Map<LocalDate, List<KanbanTask>> = CalendarPresentationPolicy.groupDueTasks(tasks, currentWorkspaceId, zoneId)

private fun monthCellDescription(
    date: LocalDate,
    taskCount: Int,
    isSelected: Boolean,
): String {
    val taskLabel = if (taskCount == 1) "1 task due" else "$taskCount tasks due"
    val selection = if (isSelected) ", selected" else ""
    return "${date.format(AccessibleDateFormatter)}, $taskLabel$selection"
}

private const val DAYS_PER_WEEK = 7
