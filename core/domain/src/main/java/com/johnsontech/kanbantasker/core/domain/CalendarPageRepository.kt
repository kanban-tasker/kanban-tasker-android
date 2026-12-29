package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CalendarPageQuery
import com.johnsontech.kanbantasker.core.model.CalendarPageRead
import com.johnsontech.kanbantasker.core.model.CalendarTaskPageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

interface CalendarPageRepository {
    val collectionOwner: Flow<CollectionOwner?>

    suspend fun read(
        query: CalendarPageQuery,
        date: LocalDate,
        anchorTaskId: Int? = null,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<CalendarPageRead>

    suspend fun next(
        query: CalendarTaskPageQuery,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<CollectionPage<KanbanTask>>
}
