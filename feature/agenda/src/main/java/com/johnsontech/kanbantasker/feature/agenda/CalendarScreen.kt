@file:Suppress("FunctionNaming") // Compose functions intentionally use PascalCase.

package com.johnsontech.kanbantasker.feature.agenda

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarViewWeek
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.johnsontech.kanbantasker.core.model.AgendaDisplayPage
import com.johnsontech.kanbantasker.core.ui.AgendaDisplayMenu
import com.johnsontech.kanbantasker.core.ui.AgendaDisplayScope
import com.johnsontech.kanbantasker.core.ui.ErrorState
import com.johnsontech.kanbantasker.core.ui.LoadingState
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarScreen(
    calendarState: CalendarUiState,
    calendarActions: CalendarActions,
    onOpenTask: (AgendaTaskTarget) -> Unit,
    onOpenScheduler: () -> Unit,
) {
    Scaffold(topBar = {
        TopAppBar(title = { Text("Calendar") }, actions = {
            AgendaDisplayMenu(AgendaDisplayPage.CALENDAR)
        })
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TextButton(onClick = onOpenScheduler, modifier = Modifier.padding(horizontal = 12.dp)) {
                Icon(Icons.Outlined.CalendarViewWeek, contentDescription = null)
                Text("Open Scheduler", modifier = Modifier.padding(start = 8.dp))
            }
            AgendaDisplayScope(AgendaDisplayPage.CALENDAR) {
                CalendarContent(
                    state = calendarState,
                    actions = calendarActions,
                    onOpenTask = onOpenTask,
                )
            }
        }
    }
}

data class CalendarActions(
    val selectDate: (LocalDate) -> Unit,
    val moveMonth: (Long) -> Unit,
    val refresh: () -> Unit,
    val loadMore: () -> Unit = {},
    val loadPrevious: () -> Unit = {},
    val rememberViewport: (Int, Int) -> Unit = { _, _ -> },
)

@Composable
private fun CalendarContent(
    state: CalendarUiState,
    actions: CalendarActions,
    onOpenTask: (AgendaTaskTarget) -> Unit,
) {
    PeriodHeader(
        label = state.month.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
        onPrevious = { actions.moveMonth(-1) },
        onNext = { actions.moveMonth(1) },
    )
    when {
        state.loading && state.agenda == null -> LoadingState("Loading calendar")
        state.error != null && state.agenda == null -> ErrorState(state.error, actions.refresh)
        else ->
            MonthScheduler(
                state,
                actions.selectDate,
                onOpenTask,
                CalendarWindowActions(actions.loadMore, actions.refresh, actions.loadPrevious, actions.rememberViewport),
            )
    }
}

@Composable
internal fun PeriodHeader(
    label: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        IconButton(onClick = onPrevious) { Icon(Icons.Outlined.ChevronLeft, "Previous period") }
        Text(label, style = MaterialTheme.typography.titleMedium)
        IconButton(onClick = onNext) { Icon(Icons.Outlined.ChevronRight, "Next period") }
    }
}
