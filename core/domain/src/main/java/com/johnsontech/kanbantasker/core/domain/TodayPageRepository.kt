package com.johnsontech.kanbantasker.core.domain

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayTaskPageQuery
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import kotlinx.coroutines.flow.Flow

interface TodayPageRepository {
    val collectionOwner: Flow<CollectionOwner?>

    /** Report each observed section cooldown before waiting for its sibling or the caller's deadline. */
    suspend fun read(
        query: TodayPageQuery,
        anchors: TodayWindowAnchors = TodayWindowAnchors(),
        expectedOwner: CollectionOwner? = null,
        onThrottleMillis: (Long) -> Unit = {},
    ): Outcome<TodayPageRead>

    suspend fun next(
        query: TodayTaskPageQuery,
        expectedOwner: CollectionOwner? = null,
    ): Outcome<CollectionPage<KanbanTask>>
}
