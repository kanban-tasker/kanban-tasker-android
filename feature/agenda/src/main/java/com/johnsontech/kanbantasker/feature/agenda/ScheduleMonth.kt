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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private val ScheduleMonthCellHeight = 64.dp

@Composable
internal fun ScheduleMonth(
    state: SchedulerUiState,
    onSelectDate: (LocalDate) -> Unit,
    onOpenTask: (AgendaTaskTarget) -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    val firstDay = remember(locale) { CalendarPresentationPolicy.firstDayOfWeek(locale) }
    val dates =
        remember(state.selectedDate, firstDay) {
            SchedulerPresentationPolicy.visibleDates(SchedulerMode.MONTH, state.selectedDate, firstDay)
        }
    val zoneId = state.zoneId
    val occurrences = state.agenda?.occurrences.orEmpty()
    val counts =
        state.pagedContent?.summary?.counts ?: remember(occurrences, dates, zoneId) {
            ScheduleOccurrenceLayout.countsByDate(occurrences, dates, zoneId)
        }
    val selected =
        if (state.pagedContent?.request?.selectedDay ==
            state.selectedDate
        ) {
            occurrences
        } else {
            remember(occurrences, state.selectedDate, zoneId) {
                ScheduleOccurrenceLayout.onDate(occurrences, state.selectedDate, zoneId)
            }
        }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "schedule-month-${state.selectedDate.year}-${state.selectedDate.monthValue}") {
            ScheduleMonthGrid(state, dates, counts, onSelectDate)
        }
        item(key = "schedule-selected-heading") {
            ScheduleSelectedHeading(state.selectedDate, counts[state.selectedDate] ?: 0)
            if (state.loading) Text("Loading selected day…", style = MaterialTheme.typography.bodySmall)
        }
        if (!state.loading && selected.isEmpty() && (counts[state.selectedDate] ?: 0) == 0) {
            item(key = "schedule-selected-empty") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                ) {
                    Text("No scheduled occurrences for this day.", Modifier.padding(16.dp))
                }
            }
        } else {
            items(selected, key = { it.id }) { occurrence ->
                ScheduleOccurrenceCard(occurrence, onOpenTask, Modifier.testTag("schedule-selected-${occurrence.id}"))
            }
        }
    }
}

@Composable
private fun ScheduleSelectedHeading(
    date: LocalDate,
    count: Int,
) {
    Column {
        Text(date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), style = MaterialTheme.typography.titleMedium)
        Text(
            if (count == 1) "1 occurrence" else "$count occurrences",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ScheduleMonthGrid(
    state: SchedulerUiState,
    dates: List<LocalDate>,
    counts: Map<LocalDate, Int>,
    onSelectDate: (LocalDate) -> Unit,
) {
    val weekdayLabels = remember { CalendarPresentationPolicy.weekdayLabels() }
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
        dates.chunked(DAYS_PER_WEEK).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    ScheduleMonthCell(
                        date = date,
                        zoneId = state.zoneId,
                        count = counts[date] ?: 0,
                        currentMonth = date.month == state.selectedDate.month,
                        selected = date == state.selectedDate,
                        today = date == state.today,
                        onSelect = onSelectDate,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
@Suppress("CyclomaticComplexMethod", "LongParameterList")
private fun ScheduleMonthCell(
    date: LocalDate,
    zoneId: ZoneId,
    count: Int,
    currentMonth: Boolean,
    selected: Boolean,
    today: Boolean,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dateLabel =
        remember(date) {
            date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.getDefault()))
        }
    val exists = date.existsIn(zoneId)
    val countLabel = "$count scheduled ${if (count == 1) "occurrence" else "occurrences"}"
    MonthCountDayCell(
        presentation =
            MonthCountDayPresentation(
                date = date,
                enabled = exists,
                count = if (exists) count else 0,
                currentMonth = currentMonth && exists,
                selected = selected,
                today = today,
                contentDescription = if (exists) "$dateLabel, $countLabel" else dateLabel,
            ),
        testTagPrefix = "schedule-month",
        cellHeight = ScheduleMonthCellHeight,
        onSelect = onSelect,
        modifier = modifier,
    )
}

private const val DAYS_PER_WEEK = 7
