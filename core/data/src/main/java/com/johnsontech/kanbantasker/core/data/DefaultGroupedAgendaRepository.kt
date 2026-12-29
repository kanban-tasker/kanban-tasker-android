package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.GroupedAgendaRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.AgendaBoardOption
import com.johnsontech.kanbantasker.core.model.AgendaBoardWindowQuery
import com.johnsontech.kanbantasker.core.model.AgendaQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GroupedAgendaQuery
import com.johnsontech.kanbantasker.core.model.GroupedAgendaRead
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject

class DefaultGroupedAgendaRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : GroupedAgendaRepository {
        private val reader = GroupedAgendaReader(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun boards(
            query: AgendaQuery,
            cursor: String?,
        ): Outcome<CollectionPage<AgendaBoardOption>> = support.call { operation -> reader.boards(query, cursor, operation::ensureCurrent) }

        override suspend fun view(
            query: GroupedAgendaQuery,
            cursor: String?,
            expectedOwner: CollectionOwner?,
        ): Outcome<GroupedAgendaRead> =
            support.call(expectedOwner = expectedOwner) { operation -> reader.view(query, cursor, operation::ensureCurrent) }

        override suspend fun summary(
            query: GroupedAgendaQuery,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { reader.summary(query, it::ensureCurrent) }

        override suspend fun groups(
            query: GroupedAgendaQuery,
            cursor: String?,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { reader.groups(query, cursor, it::ensureCurrent) }

        override suspend fun boardWindow(
            query: AgendaBoardWindowQuery,
            cursor: String?,
            expectedOwner: CollectionOwner,
        ) = support.call(expectedOwner = expectedOwner) { reader.boardWindow(query, cursor, it::ensureCurrent) }

        override suspend fun tasks(
            query: GroupedAgendaQuery,
            groupKey: String,
            cursor: String?,
            expectedOwner: CollectionOwner?,
        ): Outcome<CollectionPage<KanbanTask>> =
            support.call(expectedOwner = expectedOwner) {
                reader.tasks(query, groupKey, cursor, it::ensureCurrent)
            }
    }
