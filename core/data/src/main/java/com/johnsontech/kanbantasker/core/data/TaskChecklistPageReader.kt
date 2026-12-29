package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.TaskChecklistPage
import com.johnsontech.kanbantasker.core.model.TaskChecklistPageQuery
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class TaskChecklistPageReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun page(
        query: TaskChecklistPageQuery,
        ensureCurrent: () -> Unit,
    ): TaskChecklistPage {
        validateQuery(query)
        ensureCurrent()
        capabilities.supports("task-steps", "task-step-anchors", "task-step-before-anchors", "task-step-counts")
        ensureCurrent()
        val result = api.steps(query.workspaceId, query.taskId, query.cursor, query.pageSize, query.anchorStepId, query.beforeStepId)
        ensureCurrent()
        validateRows(query, result)
        validateProgress(query, result)
        validateSeek(query, result)
        if (query.collectionVersion != null && query.collectionVersion != result.collectionVersion) {
            throw ChecklistCollectionChangedException()
        }
        return TaskChecklistPage(
            CollectionPage(result.items, result.nextCursor, result.collectionVersion, result.totalCount),
            result.stepCounts?.completedCount,
            result.isAnchoredWindow,
        )
    }

    private fun validateQuery(query: TaskChecklistPageQuery) {
        require(query.workspaceId > 0 && query.taskId > 0)
        require(query.pageSize in 1..50)
        require((query.anchorStepId ?: 1) > 0 && (query.beforeStepId ?: 1) > 0)
        require(query.anchorStepId == null || query.beforeStepId == null)
        require(query.cursor == null || query.beforeStepId == null)
    }

    private fun validateRows(
        query: TaskChecklistPageQuery,
        result: CollectionPageWire<TaskStep>,
    ) {
        require(result.collectionVersion.isNotBlank() && result.items.size <= query.pageSize)
        require(result.items.all { it.id > 0 && it.taskId == query.taskId })
        require(result.items.distinctBy(TaskStep::id).size == result.items.size)
        val order = compareBy<TaskStep> { it.position }.thenBy { it.id }
        require(result.items.zipWithNext().all { (first, second) -> order.compare(first, second) < 0 })
        if (query.cursor == null) validateCounts(result)
    }

    private fun validateCounts(result: CollectionPageWire<TaskStep>) {
        val total = requireNotNull(result.totalCount)
        val completed = requireNotNull(result.stepCounts).completedCount
        require(total >= result.items.size && completed in 0..total)
        require(completed >= result.items.count(TaskStep::isComplete))
        require(total - completed >= result.items.count { !it.isComplete })
    }

    private fun validateProgress(
        query: TaskChecklistPageQuery,
        result: CollectionPageWire<TaskStep>,
    ) {
        val cursor = result.nextCursor
        require(cursor == null || (cursor.isNotBlank() && cursor != query.cursor && result.items.isNotEmpty()))
    }

    private fun validateSeek(
        query: TaskChecklistPageQuery,
        result: CollectionPageWire<TaskStep>,
    ) {
        if (query.cursor == null && query.anchorStepId != null) {
            require(result.isAnchoredWindow && result.items.firstOrNull()?.id == query.anchorStepId)
        }
        if (query.beforeStepId != null) {
            require(result.isAnchoredWindow && result.items.none { it.id == query.beforeStepId })
        }
    }
}

internal class ChecklistCollectionChangedException : IllegalStateException("The checklist changed. Refresh to continue.")
