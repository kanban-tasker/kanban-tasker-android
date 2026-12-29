package com.johnsontech.kanbantasker.feature.agenda

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.CalendarPageRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.CalendarAgenda
import com.johnsontech.kanbantasker.core.model.InstantValue
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.util.Locale
import javax.inject.Inject

data class CalendarUiState(
    val calendarOwner: com.johnsontech.kanbantasker.core.model.CollectionOwner? = null,
    val agenda: CalendarAgenda? = null,
    val workspaceId: Int? = null,
    val month: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val today: LocalDate = LocalDate.now(),
    val loading: Boolean = true,
    val error: String? = null,
    val pagedContent: CalendarPagedContent? = null,
    val readerGeneration: Long = 0,
)

@HiltViewModel
class CalendarViewModel
    @Inject
    constructor(
        private val repository: AgendaRepository,
        private val workspaces: WorkspaceRepository,
        private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
        calendarPages: CalendarPageRepository? = null,
    ) : ViewModel() {
        private val restoredDate = savedStateHandle.get<Long>(SELECTED_DATE_KEY)?.let(LocalDate::ofEpochDay) ?: LocalDate.now()
        private val mutableState =
            MutableStateFlow(
                CalendarUiState(
                    month = YearMonth.from(restoredDate),
                    selectedDate = restoredDate,
                ),
            )
        private val generation = GenerationGuard()
        private var refreshJob: Job? = null
        private val paged = calendarPages?.let { CalendarPagedLoader(it, viewModelScope, mutableState) }
        val state: StateFlow<CalendarUiState> = mutableState.asStateFlow()

        init {
            viewModelScope.launch {
                workspaces.selectedWorkspaceId.collect(::requestRefresh)
            }
        }

        fun selectDate(value: LocalDate) {
            val previousMonth = mutableState.value.month
            mutableState.value = mutableState.value.copy(selectedDate = value, month = YearMonth.from(value))
            persistSelection()
            if (paged != null || previousMonth != YearMonth.from(value)) refresh()
        }

        fun moveMonth(delta: Long) {
            val selectedDate = mutableState.value.selectedDate.plusMonths(delta)
            mutableState.value = mutableState.value.copy(selectedDate = selectedDate, month = YearMonth.from(selectedDate))
            persistSelection()
            refresh()
        }

        fun refresh() {
            requestRefresh(workspaces.selectedWorkspaceId.value)
        }

        fun loadMore() {
            paged?.next()
        }

        fun loadPrevious() {
            paged?.next(preceding = true)
        }

        fun rememberViewport(
            taskId: Int,
            offset: Int,
        ) {
            paged?.rememberViewport(taskId, offset)
        }

        private fun requestRefresh(workspaceId: Int?) {
            mutableState.value = mutableState.value.copy(today = LocalDate.now())
            if (paged != null) {
                paged.load(workspaceId)
                return
            }
            val requestGeneration = generation.advance()
            refreshJob?.cancel()
            refreshJob = viewModelScope.launch { load(workspaceId, requestGeneration) }
        }

        private suspend fun load(
            workspaceId: Int?,
            requestGeneration: Long,
        ) {
            if (workspaceId == null) {
                publishNoWorkspace(requestGeneration)
                return
            }
            if (!generation.owns(requestGeneration)) return
            val current = mutableState.value
            val cells =
                SchedulerMath.monthCells(
                    current.month,
                    CalendarPresentationPolicy.firstDayOfWeek(Locale.getDefault()),
                )
            val query =
                AgendaQuery(
                    scope = AgendaScope.CURRENT,
                    workspaceId = workspaceId,
                    from =
                        InstantValue(
                            cells
                                .first()
                                .minusDays(1)
                                .atStartOfDay()
                                .toInstant(ZoneOffset.UTC),
                        ),
                    to =
                        InstantValue(
                            cells
                                .last()
                                .plusDays(2)
                                .atStartOfDay()
                                .toInstant(ZoneOffset.UTC),
                        ),
                )
            mutableState.value = current.copy(workspaceId = workspaceId, loading = true, error = null)
            val result = repository.calendar(query)
            if (!generation.owns(requestGeneration)) return
            mutableState.value =
                when (result) {
                    is Outcome.Success -> mutableState.value.copy(agenda = result.value, loading = false, error = null)
                    is Outcome.Failure -> mutableState.value.copy(loading = false, error = result.error.message)
                }
        }

        private fun publishNoWorkspace(requestGeneration: Long) {
            if (!generation.owns(requestGeneration)) return
            mutableState.value = mutableState.value.copy(agenda = null, workspaceId = null, loading = false, error = null)
        }

        private fun persistSelection() {
            savedStateHandle[SELECTED_DATE_KEY] = mutableState.value.selectedDate.toEpochDay()
        }

        private companion object {
            const val SELECTED_DATE_KEY = "calendar.selectedDate"
        }
    }
