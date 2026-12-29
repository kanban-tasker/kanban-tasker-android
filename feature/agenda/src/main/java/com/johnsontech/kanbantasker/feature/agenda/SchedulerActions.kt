package com.johnsontech.kanbantasker.feature.agenda

import com.johnsontech.kanbantasker.core.model.ScheduleDisplayMode
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import java.time.LocalDate

data class SchedulerActions(
    val selectDate: (LocalDate) -> Unit,
    val setMode: (SchedulerMode) -> Unit,
    val movePeriod: (Long) -> Unit,
    val setAllWorkspaces: (Boolean) -> Unit,
    val openFilters: () -> Unit,
    val dismissFilters: () -> Unit,
    val updateQuery: (String) -> Unit,
    val selectBoard: (Int?) -> Unit,
    val selectColumn: (String?) -> Unit,
    val selectTag: (String?) -> Unit,
    val selectPriority: (String?) -> Unit,
    val selectDisplayMode: (ScheduleDisplayMode) -> Unit,
    val setIncludeArchived: (Boolean) -> Unit,
    val setExcludeCompleted: (Boolean) -> Unit,
    val resetFilters: () -> Unit,
    val applyFilters: () -> Unit,
    val refresh: () -> Unit,
    val loadMore: () -> Unit = {},
    val searchFacet: (ScheduleFacetKind, String) -> Unit = { _, _ -> },
    val loadMoreFacet: (ScheduleFacetKind) -> Unit = {},
)
