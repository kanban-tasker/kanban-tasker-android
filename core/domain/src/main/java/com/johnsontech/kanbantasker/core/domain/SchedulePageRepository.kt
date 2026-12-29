package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ScheduleDaysQuery
import com.johnsontech.kanbantasker.core.model.ScheduleDaysSummary
import com.johnsontech.kanbantasker.core.model.ScheduleFacet
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.SchedulePageQuery
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import com.johnsontech.kanbantasker.core.model.SchedulePreparation
import java.time.LocalDate

interface SchedulePageRepository {
    suspend fun read(
        query: SchedulePageQuery,
        projectionId: String? = null,
        cursor: String? = null,
    ): Outcome<SchedulePageRead>

    suspend fun status(projectionId: String): Outcome<SchedulePreparation>

    suspend fun days(
        projectionId: String,
        query: ScheduleDaysQuery,
    ): Outcome<ScheduleDaysSummary>

    suspend fun dayPage(
        projectionId: String,
        query: ScheduleDaysQuery,
        date: LocalDate,
        cursor: String?,
    ): Outcome<CollectionPage<ScheduleOccurrence>>

    suspend fun facets(
        projectionId: String,
        kind: ScheduleFacetKind,
        query: String,
        cursor: String?,
    ): Outcome<CollectionPage<ScheduleFacet>>
}
