package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SchedulePageRepository
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.ScheduleDaysQuery
import com.johnsontech.kanbantasker.core.model.ScheduleDaysSummary
import com.johnsontech.kanbantasker.core.model.ScheduleFacet
import com.johnsontech.kanbantasker.core.model.ScheduleFacetKind
import com.johnsontech.kanbantasker.core.model.ScheduleOccurrence
import com.johnsontech.kanbantasker.core.model.SchedulePageQuery
import com.johnsontech.kanbantasker.core.model.SchedulePageRead
import com.johnsontech.kanbantasker.core.model.SchedulePreparation
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import java.time.LocalDate
import javax.inject.Inject

class DefaultSchedulePageRepository
    @Inject
    constructor(
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : SchedulePageRepository {
        private val reader = SchedulePageReader(api)

        override suspend fun read(
            query: SchedulePageQuery,
            projectionId: String?,
            cursor: String?,
        ): Outcome<SchedulePageRead> = support.call { reader.read(query, projectionId, cursor, it::ensureCurrent) }

        override suspend fun status(projectionId: String): Outcome<SchedulePreparation> = support.call { reader.status(projectionId) }

        override suspend fun days(
            projectionId: String,
            query: ScheduleDaysQuery,
        ): Outcome<ScheduleDaysSummary> = support.call { reader.days(projectionId, query) }

        override suspend fun dayPage(
            projectionId: String,
            query: ScheduleDaysQuery,
            date: LocalDate,
            cursor: String?,
        ): Outcome<CollectionPage<ScheduleOccurrence>> = support.call { reader.dayPage(projectionId, query, date, cursor) }

        override suspend fun facets(
            projectionId: String,
            kind: ScheduleFacetKind,
            query: String,
            cursor: String?,
        ): Outcome<CollectionPage<ScheduleFacet>> = support.call { reader.facets(projectionId, kind, query, cursor) }
    }
