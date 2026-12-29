@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrenceKind
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private val SchedulerHourHeight = 64.dp
private val SchedulerMinimumDayWidth = 240.dp
private val SchedulerTimeGutterWidth = 58.dp

@Composable
internal fun ScheduleTimeline(
    state: SchedulerUiState,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    onCreateSlot: (SchedulerSlotTarget) -> Unit,
    verticalScroll: ScrollState = rememberScrollState(),
) {
    val firstDay = CalendarPresentationPolicy.firstDayOfWeek()
    val dates =
        remember(state.mode, state.selectedDate, firstDay) {
            SchedulerPresentationPolicy.visibleDates(state.mode, state.selectedDate, firstDay)
        }
    val occurrences = state.agenda?.occurrences.orEmpty()
    val horizontalScroll = rememberScrollState()
    val gutterWidth = rememberTimeGutterWidth()
    val density = LocalDensity.current
    LaunchedEffect(state.mode, state.selectedDate) {
        verticalScroll.scrollTo(with(density) { (SchedulerHourHeight * DEFAULT_SCROLL_HOUR).roundToPx() })
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 8.dp, top = 8.dp, bottom = 8.dp)) {
        val availableWidth = (maxWidth - gutterWidth).coerceAtLeast(1.dp)
        val dayWidth =
            if (dates.size == 1) availableWidth else (availableWidth / dates.size).coerceAtLeast(SchedulerMinimumDayWidth)
        Column(Modifier.fillMaxSize()) {
            ScheduleTimelineHeader(dates, occurrences, state.zoneId, horizontalScroll, dayWidth, gutterWidth, onOpenTask)
            TimelineBody(
                dates,
                state,
                occurrences,
                horizontalScroll,
                verticalScroll,
                onOpenTask,
                onCreateSlot,
                dayWidth,
                gutterWidth,
                Modifier.weight(1f),
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun TimelineBody(
    dates: List<LocalDate>,
    state: SchedulerUiState,
    occurrences: List<ScheduleOccurrence>,
    horizontalScroll: ScrollState,
    verticalScroll: ScrollState,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    onCreateSlot: (SchedulerSlotTarget) -> Unit,
    dayWidth: Dp,
    gutterWidth: Dp,
    modifier: Modifier,
) {
    Row(
        modifier =
            modifier.fillMaxWidth().testTag("scheduler-time-scroll").verticalScroll(verticalScroll),
    ) {
        TimeGutter(gutterWidth)
        Row(Modifier.weight(1f).horizontalScroll(horizontalScroll)) {
            dates.forEach { date ->
                SchedulerDay(
                    date = date,
                    state = state,
                    occurrences = occurrences,
                    zoneId = state.zoneId,
                    dayWidth = dayWidth,
                    onOpenTask = onOpenTask,
                    onCreateSlot = onCreateSlot,
                )
            }
        }
    }
}

@Composable
private fun rememberTimeGutterWidth(): Dp {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall
    val density = LocalDensity.current
    return remember(measurer, style, density) {
        val pixels =
            (0 until HOURS_PER_DAY).maxOf { hour ->
                measurer.measure(hourLabel(hour), style, maxLines = 1, softWrap = false).size.width
            }
        with(density) { (pixels.toDp() + 6.dp).coerceAtLeast(SchedulerTimeGutterWidth) }
    }
}

@Composable
private fun TimeGutter(width: Dp) {
    val density = LocalDensity.current
    Column(Modifier.width(width)) {
        repeat(HOURS_PER_DAY) { hour ->
            Text(
                hourLabel(hour),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(
                            density.timelineRowHeight(hour * MINUTES_PER_HOUR, MINUTES_PER_HOUR),
                        ).padding(end = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
@Suppress("LongParameterList")
private fun SchedulerDay(
    date: LocalDate,
    state: SchedulerUiState,
    occurrences: List<ScheduleOccurrence>,
    zoneId: ZoneId,
    dayWidth: Dp,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    onCreateSlot: (SchedulerSlotTarget) -> Unit,
) {
    val density = LocalDensity.current
    val blocks = remember(occurrences, date, zoneId) { ScheduleOccurrenceLayout.timedBlocks(occurrences, date, zoneId) }
    Column(Modifier.width(dayWidth)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(timelinePosition(MINUTES_PER_DAY))
                .testTag("scheduler-timeline-$date"),
        ) {
            Column {
                repeat(SLOTS_PER_DAY) { slot ->
                    val minute = slot * SLOT_MINUTES
                    val target = SchedulerPresentationPolicy.slotTarget(state, date, minute, zoneId)
                    Box(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(density.timelineRowHeight(minute, SLOT_MINUTES))
                                .testTag("scheduler-slot-$date-$minute")
                                .semantics {
                                    contentDescription =
                                        when {
                                            target != null -> "Create task at ${minuteLabel(minute)}"
                                            state.filters.boardId == null ->
                                                "${minuteLabel(minute)}, select a board in Filters to create a task"
                                            else -> "${minuteLabel(minute)}, unavailable"
                                        }
                                }.clickable(enabled = target != null) { target?.let(onCreateSlot) },
                    ) {
                        if (slot % SLOTS_PER_HOUR == 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
            VerticalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)
            if (date == state.today) CurrentTimeLine()
            blocks.forEach { block -> TimedOccurrenceCard(block, block.timeLabel(date, zoneId), dayWidth, onOpenTask) }
        }
    }
}

@Composable
private fun CurrentTimeLine() {
    val now = LocalTime.now()
    val minute = now.hour * MINUTES_PER_HOUR + now.minute
    HorizontalDivider(
        modifier = Modifier.fillMaxWidth().offset(y = timelinePosition(minute)),
        thickness = 2.dp,
        color = MaterialTheme.colorScheme.error,
    )
}

@Composable
private fun TimedOccurrenceCard(
    block: SchedulerOccurrenceBlock,
    timeLabel: String,
    dayWidth: Dp,
    onOpenTask: (AgendaTaskTarget) -> Unit,
) {
    val laneWidth = dayWidth / block.laneCount
    val sideInset = minOf(2.dp, laneWidth / 4)
    val top = timelinePosition(block.startMinute)
    val occurrence = block.occurrence
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val titleHeight =
        with(density) {
            measurer
                .measure(occurrence.title, MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false)
                .size.height
                .toDp()
        }
    val timeHeight =
        with(density) {
            measurer
                .measure(timeLabel, MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                .size.height
                .toDp()
        }
    val height =
        (SchedulerHourHeight * ((block.endMinute - block.startMinute) / MINUTES_PER_HOUR.toFloat()))
            .coerceAtLeast(36.dp)
            .coerceAtLeast(titleHeight + TimedCardPadding * 2)
    Card(
        modifier =
            Modifier
                .offset(x = laneWidth * block.lane + sideInset, y = top)
                .width(laneWidth - sideInset * 2)
                .height(height)
                .testTag("scheduler-occurrence-${occurrence.id}")
                .semantics { contentDescription = "${occurrence.accessibilityDescription}, $timeLabel" }
                .clickable { onOpenTask(occurrence.target) },
        colors = CardDefaults.cardColors(containerColor = occurrence.containerColor()),
    ) {
        ScheduleTimedCardContent(occurrence.title, timeLabel, height, titleHeight, timeHeight)
    }
}

@Composable
internal fun ScheduleOccurrenceCard(
    occurrence: ScheduleOccurrence,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { contentDescription = occurrence.accessibilityDescription }
                .clickable { onOpenTask(occurrence.target) },
        colors = CardDefaults.cardColors(containerColor = occurrence.containerColor()),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(occurrence.title, style = MaterialTheme.typography.titleSmall)
            Text(
                "${occurrence.kind.label} • ${occurrence.boardName} • ${occurrence.columnName}",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private val ScheduleOccurrence.target: AgendaTaskTarget
    get() = AgendaTaskTarget(workspaceId, boardId, taskId)

private val ScheduleOccurrence.accessibilityDescription: String
    get() = "$title, ${kind.label}, $boardName, $columnName, priority $priority"

@Composable
private fun ScheduleOccurrence.containerColor() =
    when (kind) {
        ScheduleOccurrenceKind.DUE -> MaterialTheme.colorScheme.tertiaryContainer
        ScheduleOccurrenceKind.START -> MaterialTheme.colorScheme.secondaryContainer
        ScheduleOccurrenceKind.WORK_BLOCK -> MaterialTheme.colorScheme.primaryContainer
    }

private val ScheduleOccurrenceKind.label: String
    get() =
        when (this) {
            ScheduleOccurrenceKind.DUE -> "Due"
            ScheduleOccurrenceKind.START -> "Start"
            ScheduleOccurrenceKind.WORK_BLOCK -> "Work block"
        }

private fun timelinePosition(minute: Int): Dp = SchedulerHourHeight * (minute / MINUTES_PER_HOUR.toFloat())

// Round absolute boundaries so adjacent rows meet at the same pixel as cards and grid lines.
private fun Density.timelineRowHeight(
    start: Int,
    minutes: Int,
): Dp = (timelinePosition(start + minutes).roundToPx() - timelinePosition(start).roundToPx()).toDp()

private fun hourLabel(hour: Int): String = minuteLabel(hour * MINUTES_PER_HOUR)

private fun minuteLabel(value: Int): String {
    val bounded = value.coerceIn(0, MINUTES_PER_DAY)
    val hour = if (bounded == MINUTES_PER_DAY) 0 else bounded / MINUTES_PER_HOUR
    val minute = bounded % MINUTES_PER_HOUR
    return "%d:%02d %s".format(
        when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        },
        minute,
        if (bounded < 12 * MINUTES_PER_HOUR || bounded == MINUTES_PER_DAY) "AM" else "PM",
    )
}

private const val HOURS_PER_DAY = 24
private const val MINUTES_PER_HOUR = 60
private const val MINUTES_PER_DAY = HOURS_PER_DAY * MINUTES_PER_HOUR
private const val SLOT_MINUTES = 30
private const val SLOTS_PER_HOUR = MINUTES_PER_HOUR / SLOT_MINUTES
private const val SLOTS_PER_DAY = HOURS_PER_DAY * SLOTS_PER_HOUR
private const val DEFAULT_SCROLL_HOUR = 7
