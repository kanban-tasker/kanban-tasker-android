package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AgendaBoardOption
import com.johnsontech.kanbantasker.core.model.AgendaBoardWindowQuery
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.GroupedAgendaSummary
import com.johnsontech.kanbantasker.core.model.KanbanTask
import kotlinx.coroutines.flow.Flow

interface GroupedAgendaRepository {
    val collectionOwner: Flow<CollectionOwner?>

    suspend fun boards(
        query: AgendaQuery,
        cursor: String? = null,
    ): Outcome<CollectionPage<AgendaBoardOption>>

    suspend fun view(
        query: GroupedAgendaQuery,
        cursor: String? = null,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<GroupedAgendaRead>

    suspend fun summary(
        query: GroupedAgendaQuery,
        expectedOwner: CollectionOwner,
    ): Outcome<GroupedAgendaSummary>

    suspend fun groups(
        query: GroupedAgendaQuery,
        cursor: String? = null,
        expectedOwner: CollectionOwner,
    ): Outcome<CollectionPage<com.johnsontech.kanbantasker.core.model.AgendaGroupSummary>>

    suspend fun boardWindow(
        query: AgendaBoardWindowQuery,
        cursor: String? = null,
        expectedOwner: CollectionOwner,
    ): Outcome<CollectionPage<AgendaBoardOption>>

    suspend fun tasks(
        query: GroupedAgendaQuery,
        groupKey: String,
        cursor: String?,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<CollectionPage<KanbanTask>>
}
