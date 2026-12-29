package com.johnsontech.kanbantasker.feature.agenda

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.common.GenerationGuard
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AgendaRepository
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.AgendaScope
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.ScheduleAgenda
import com.johnsontech.kanbantasker.core.model.ScheduleDisplayMode
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import javax.inject.Inject

@HiltViewModel
@Suppress("TooManyFunctions")
class SchedulerViewModel
    @Inject
    constructor(
        private val repository: AgendaRepository,
        private val workspaces: WorkspaceRepository,
        private val savedStateHandle: SavedStateHandle = SavedStateHandle(),
        pagedRepository: SchedulePageRepository? = null,
    ) : ViewModel() {
        private val zoneId: ZoneId get() = ZoneId.systemDefault()
        private val mutableState = MutableStateFlow(restoreState())
        private val generation = GenerationGuard()
        private var refreshJob: Job? = null
        private val paged = pagedRepository?.let { SchedulerPagedLoader(it, viewModelScope, mutableState) }
        private val facets = pagedRepository?.let { SchedulerFacetPager(it, viewModelScope, mutableState) }
        val state: StateFlow<SchedulerUiState> = mutableState.asStateFlow()

        init {
            viewModelScope.launch {
                state.collect { if (it.filterSheetOpen) facets?.open() }
            }
            viewModelScope.launch {
                workspaces.selectedWorkspaceId.collect { workspaceId ->
                    if (mutableState.value.selectedWorkspaceId != workspaceId) {
                        paged?.cancel()
                        facets?.reset()
                        mutableState.value =
                            mutableState.value.copy(agenda = null, pagedContent = null, filterOptions = SchedulerFilterOptions())
                    }
                    mutableState.value = mutableState.value.copy(selectedWorkspaceId = workspaceId)
                    if (mutableState.value.active) requestRefresh()
                }
            }
        }

        fun setActive(value: Boolean) {
            if (mutableState.value.active == value) return
            mutableState.value = mutableState.value.copy(active = value)
            if (value) {
                requestRefresh()
            } else {
                paged?.cancel()
                generation.advance()
                refreshJob?.cancel()
            }
        }

        fun refreshTimeZone() {
            val current = mutableState.value
            val zone = zoneId
            if (current.active && current.zoneId != zone) {
                requestRefresh()
            } else {
                mutableState.value = current.withCalendarZone(zone)
            }
        }

        fun selectDate(value: LocalDate) {
            val previous = mutableState.value.selectedDate
            mutableState.value = mutableState.value.copy(selectedDate = value)
            persist()
            val changedMonth = previous.month != value.month || previous.year != value.year
            if (paged != null ||
                mutableState.value.mode != SchedulerMode.MONTH ||
                changedMonth
            ) {
                requestRefresh()
            }
        }

        fun setMode(value: SchedulerMode) {
            if (mutableState.value.mode == value) return
            mutableState.value = mutableState.value.copy(mode = value)
            persist()
            requestRefresh()
        }

        fun movePeriod(delta: Long) {
            mutableState.value =
                mutableState.value.copy(
                    selectedDate = SchedulerPresentationPolicy.moveDate(mutableState.value.mode, mutableState.value.selectedDate, delta),
                )
            persist()
            requestRefresh()
        }

        fun setAllWorkspaces(value: Boolean) {
            if (mutableState.value.allWorkspaces == value) return
            mutableState.value = mutableState.value.copy(allWorkspaces = value)
            facets?.reset()
            mutableState.value = mutableState.value.copy(filterOptions = SchedulerFilterOptions())
            persist()
            requestRefresh()
        }

        fun openFilters() {
            mutableState.value = mutableState.value.copy(filterSheetOpen = true, draftFilters = mutableState.value.filters)
            facets?.open()
        }

        fun dismissFilters() {
            mutableState.value = mutableState.value.copy(filterSheetOpen = false, draftFilters = mutableState.value.filters)
        }

        fun updateDraft(transform: (SchedulerFilters) -> SchedulerFilters) {
            mutableState.value = mutableState.value.copy(draftFilters = transform(mutableState.value.draftFilters))
        }

        fun resetDraftFilters() {
            mutableState.value = mutableState.value.copy(draftFilters = SchedulerFilters())
        }

        fun applyFilters() {
            mutableState.value =
                mutableState.value.copy(
                    filters = mutableState.value.draftFilters.normalized(),
                    draftFilters = mutableState.value.draftFilters.normalized(),
                    filterSheetOpen = false,
                )
            persist()
            requestRefresh()
        }

        fun refresh() {
            requestRefresh()
        }

        fun loadMore() {
            paged?.next()
        }

        fun searchFacet(
            kind: ScheduleFacetKind,
            query: String,
        ) {
            facets?.search(kind, query)
        }

        fun loadMoreFacet(kind: ScheduleFacetKind) {
            facets?.next(kind)
        }

        fun slotTarget(
            date: LocalDate,
            minuteOfDay: Int,
        ): SchedulerSlotTarget? = SchedulerPresentationPolicy.slotTarget(mutableState.value, date, minuteOfDay, zoneId)

        private fun requestRefresh() {
            if (paged != null) {
                paged.refresh()
                return
            }
            val current = mutableState.value.withCalendarZone(zoneId)
            mutableState.value = current
            if (!current.active) return
            val requestGeneration = generation.advance()
            refreshJob?.cancel()
            refreshJob = viewModelScope.launch { load(requestGeneration) }
        }

        private suspend fun load(requestGeneration: Long) {
            val current = mutableState.value
            if (!current.allWorkspaces && current.selectedWorkspaceId == null) {
                publishNoWorkspace(requestGeneration)
                return
            }
            val firstDay = CalendarPresentationPolicy.firstDayOfWeek(Locale.getDefault())
            val zone = current.zoneId
            val range = SchedulerPresentationPolicy.range(current.mode, current.selectedDate, zone, firstDay)
            if (range.from == range.to) {
                val emptyDay = ScheduleAgenda(InstantValue(range.from), InstantValue(range.to))
                mutableState.value = current.copy(agenda = emptyDay, loading = false, error = null)
                return
            }
            val filters = current.filters
            val query =
                AgendaQuery(
                    scope = if (current.allWorkspaces) AgendaScope.ALL else AgendaScope.CURRENT,
                    workspaceId = current.selectedWorkspaceId.takeUnless { current.allWorkspaces },
                    boardId = filters.boardId,
                    from = InstantValue(range.from),
                    to = InstantValue(range.to),
                    query = filters.query.ifBlank { null },
                    priority = filters.priority,
                    columnName = filters.columnName,
                    tag = filters.tag,
                    displayMode = filters.displayMode,
                    includeArchived = filters.includeArchived,
                    excludeCompleted = filters.excludeCompleted,
                    timeZoneId = zone.id,
                )
            mutableState.value = current.copy(loading = true, error = null)
            val result = repository.schedule(query)
            if (!generation.owns(requestGeneration) || zoneId != zone) return
            mutableState.value =
                when (result) {
                    is Outcome.Success ->
                        mutableState.value.copy(
                            agenda = result.value,
                            filterOptions = mutableState.value.filterOptions.merge(result.value),
                            loading = false,
                            error = null,
                        )
                    is Outcome.Failure -> mutableState.value.copy(loading = false, error = result.error.message)
                }
        }

        private fun publishNoWorkspace(requestGeneration: Long) {
            if (!generation.owns(requestGeneration)) return
            mutableState.value = mutableState.value.copy(agenda = null, loading = false, error = null)
        }

        @Suppress("CyclomaticComplexMethod")
        private fun restoreState(): SchedulerUiState {
            val date = savedStateHandle.get<Long>(DATE_KEY)?.let(LocalDate::ofEpochDay) ?: LocalDate.now()
            val mode = savedStateHandle.get<String>(MODE_KEY)?.let { saved -> SchedulerMode.entries.firstOrNull { it.name == saved } }
            val displayMode =
                savedStateHandle
                    .get<String>(DISPLAY_MODE_KEY)
                    ?.let { saved -> ScheduleDisplayMode.entries.firstOrNull { it.name == saved } }
            val filters =
                SchedulerFilters(
                    query = savedStateHandle[QUERY_KEY] ?: "",
                    boardId = savedStateHandle[BOARD_KEY],
                    columnName = savedStateHandle[COLUMN_KEY],
                    tag = savedStateHandle[TAG_KEY],
                    priority = savedStateHandle[PRIORITY_KEY],
                    displayMode = displayMode ?: ScheduleDisplayMode.ALL,
                    includeArchived = savedStateHandle[ARCHIVED_KEY] ?: false,
                    excludeCompleted = savedStateHandle[COMPLETED_KEY] ?: true,
                ).normalized()
            return SchedulerUiState(
                selectedDate = date,
                mode = mode ?: SchedulerMode.WEEK,
                allWorkspaces = savedStateHandle[ALL_WORKSPACES_KEY] ?: false,
                filters = filters,
                draftFilters = filters,
            )
        }

        private fun persist() {
            val state = mutableState.value
            savedStateHandle[DATE_KEY] = state.selectedDate.toEpochDay()
            savedStateHandle[MODE_KEY] = state.mode.name
            savedStateHandle[ALL_WORKSPACES_KEY] = state.allWorkspaces
            savedStateHandle[QUERY_KEY] = state.filters.query
            savedStateHandle[BOARD_KEY] = state.filters.boardId
            savedStateHandle[COLUMN_KEY] = state.filters.columnName
            savedStateHandle[TAG_KEY] = state.filters.tag
            savedStateHandle[PRIORITY_KEY] = state.filters.priority
            savedStateHandle[DISPLAY_MODE_KEY] = state.filters.displayMode.name
            savedStateHandle[ARCHIVED_KEY] = state.filters.includeArchived
            savedStateHandle[COMPLETED_KEY] = state.filters.excludeCompleted
        }

        private fun SchedulerFilters.normalized(): SchedulerFilters =
            copy(
                query = query.trim(),
                columnName = columnName?.trim()?.takeIf(String::isNotEmpty),
                tag = tag?.trim()?.takeIf(String::isNotEmpty),
                priority = priority?.trim()?.takeIf(String::isNotEmpty),
            )

        private companion object {
            const val DATE_KEY = "scheduler.date"
            const val MODE_KEY = "scheduler.mode"
            const val ALL_WORKSPACES_KEY = "scheduler.allWorkspaces"
            const val QUERY_KEY = "scheduler.query"
            const val BOARD_KEY = "scheduler.board"
            const val COLUMN_KEY = "scheduler.column"
            const val TAG_KEY = "scheduler.tag"
            const val PRIORITY_KEY = "scheduler.priority"
            const val DISPLAY_MODE_KEY = "scheduler.displayMode"
            const val ARCHIVED_KEY = "scheduler.archived"
            const val COMPLETED_KEY = "scheduler.excludeCompleted"
        }
    }
