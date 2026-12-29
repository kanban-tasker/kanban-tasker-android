@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
@Suppress("LongParameterList")
internal fun ScheduleTimelineHeader(
    dates: List<LocalDate>,
    occurrences: List<ScheduleOccurrence>,
    zoneId: ZoneId,
    horizontalScroll: ScrollState,
    dayWidth: Dp,
    gutterWidth: Dp,
    onOpenTask: (AgendaTaskTarget) -> Unit,
) {
    val density = LocalDensity.current
    val hasAllDay =
        remember(occurrences, dates, zoneId) {
            dates.any { ScheduleOccurrenceLayout.allDay(occurrences, it, zoneId).isNotEmpty() }
        }
    val allDayHeight = (if (hasAllDay) SchedulerAllDayHeight else 28.dp) * density.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth()) {
        Spacer(Modifier.width(gutterWidth))
        Row(Modifier.weight(1f).testTag("scheduler-grid-viewport").horizontalScroll(horizontalScroll)) {
            dates.forEach { date ->
                Column(Modifier.width(dayWidth).testTag("scheduler-day-column-$date")) {
                    Text(
                        date.format(DateTimeFormatter.ofPattern("EEE, MMM d")),
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(SchedulerHeaderHeight * density.fontScale.coerceAtLeast(1f))
                                .padding(8.dp)
                                .testTag("scheduler-day-heading-$date"),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    ScheduleAllDayLane(
                        date,
                        ScheduleOccurrenceLayout.allDay(occurrences, date, zoneId),
                        onOpenTask,
                        allDayHeight,
                    )
                }
            }
        }
    }
}

private val SchedulerHeaderHeight = 44.dp
private val SchedulerAllDayHeight = 76.dp
