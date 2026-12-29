package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.CalendarPageRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageRead
import com.johnsontech.kanbantasker.core.model.CalendarTaskPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import java.time.LocalDate
import javax.inject.Inject

class DefaultCalendarPageRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : CalendarPageRepository {
        private val reader = CalendarPageReader(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun read(
            query: CalendarPageQuery,
            date: LocalDate,
            anchorTaskId: Int?,
            expectedOwner: CollectionOwner?,
        ): Outcome<CalendarPageRead> =
            support.call(expectedOwner = expectedOwner) { operation ->
                reader.read(query, date, anchorTaskId, operation::ensureCurrent)
            }

        override suspend fun next(
            query: CalendarTaskPageQuery,
            expectedOwner: CollectionOwner?,
        ): Outcome<CollectionPage<KanbanTask>> =
            support.call(expectedOwner = expectedOwner) {
                reader.next(
                    query.calendar,
                    query.date,
                    query.collectionVersion,
                    query.cursor,
                    CalendarDaySeek(query.anchorTaskId, query.beforeTaskId),
                )
            }
    }
