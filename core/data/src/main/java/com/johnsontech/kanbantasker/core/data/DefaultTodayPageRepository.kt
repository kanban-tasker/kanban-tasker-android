package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayTaskPageQuery
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject

class DefaultTodayPageRepository
    @Inject
    constructor(
        ownerSource: WorkspaceCatalogRepository,
        api: KanbanApiService,
        private val support: RepositorySupport,
    ) : TodayPageRepository {
        private val reader = TodayPageReader(api)
        override val collectionOwner = ownerSource.collectionOwner

        override suspend fun read(
            query: TodayPageQuery,
            anchors: TodayWindowAnchors,
            expectedOwner: CollectionOwner?,
            onThrottleMillis: (Long) -> Unit,
        ): Outcome<TodayPageRead> =
            support.call(expectedOwner = expectedOwner) { operation ->
                reader.read(query, anchors, onThrottleMillis, operation::ensureCurrent)
            }

        override suspend fun next(
            query: TodayTaskPageQuery,
            expectedOwner: CollectionOwner?,
        ): Outcome<CollectionPage<KanbanTask>> = support.call(expectedOwner = expectedOwner) { reader.next(query) }
    }
