package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskActivityPage
import com.johnsontech.kanbantasker.core.model.TaskActivityPageQuery
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class TaskActivityPageReader(
    private val api: KanbanApiService,
) {
    suspend fun page(
        query: TaskActivityPageQuery,
        ensureCurrent: () -> Unit,
    ): TaskActivityPage {
        validateQuery(query)
        ensureCurrent()
        PagingCapabilitiesReader(api).supports("task-activity", "task-activity-anchors", "task-activity-before-anchors")
        ensureCurrent()
        val result = api.taskActivity(query.workspaceId, query.taskId, query.cursor, 50, query.anchorActivityId, query.beforeActivityId)
        ensureCurrent()
        validateRows(query, result)
        validateSeek(query, result)
        if (query.collectionVersion != null && query.collectionVersion != result.collectionVersion) {
            throw ActivityCollectionChangedException()
        }
        return TaskActivityPage(
            CollectionPage(result.items, result.nextCursor, result.collectionVersion, result.totalCount),
            result.isAnchoredWindow,
        )
    }

    private fun validateQuery(query: TaskActivityPageQuery) {
        require(query.workspaceId > 0 && query.taskId > 0)
        require((query.anchorActivityId ?: 1) > 0 && (query.beforeActivityId ?: 1) > 0)
        require(query.anchorActivityId == null || query.beforeActivityId == null)
        require(query.cursor == null || query.beforeActivityId == null)
    }

    private fun validateRows(
        query: TaskActivityPageQuery,
        result: CollectionPageWire<TaskActivityEntry>,
    ) {
        require(result.collectionVersion.isNotBlank() && result.items.size <= 50)
        require(result.items.all { it.id > 0 && it.taskId == query.taskId && it.deletedAt == null })
        require(result.items.distinctBy(TaskActivityEntry::id).size == result.items.size)
        val order = compareByDescending<TaskActivityEntry> { it.createdAt }.thenByDescending { it.id }
        require(result.items.zipWithNext().all { (first, second) -> order.compare(first, second) < 0 })
        if (query.cursor == null) require(requireNotNull(result.totalCount) >= result.items.size)
        validateProgress(query, result)
    }

    private fun validateProgress(
        query: TaskActivityPageQuery,
        result: CollectionPageWire<TaskActivityEntry>,
    ) {
        val cursor = result.nextCursor
        require(cursor == null || (cursor.isNotBlank() && cursor != query.cursor && result.items.isNotEmpty()))
    }

    private fun validateSeek(
        query: TaskActivityPageQuery,
        result: CollectionPageWire<TaskActivityEntry>,
    ) {
        if (query.cursor == null && query.anchorActivityId != null) {
            require(result.isAnchoredWindow && result.items.firstOrNull()?.id == query.anchorActivityId)
        }
        if (query.beforeActivityId != null) {
            require(result.isAnchoredWindow && result.items.none { it.id == query.beforeActivityId })
        }
    }
}

internal class ActivityCollectionChangedException : IllegalStateException("The activity changed. Refresh to continue.")
