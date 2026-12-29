package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.TaskAttachment
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.TaskAttachmentWire

internal class TaskAttachmentPageReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun page(
        query: TaskAttachmentPageQuery,
        ensureCurrent: () -> Unit,
    ): TaskAttachmentPage {
        validateQuery(query)
        ensureCurrent()
        check(capabilities.supports("task-attachments", "task-attachment-anchors", "task-attachment-before-anchors"))
        ensureCurrent()
        val page =
            api.attachments(
                query.workspaceId,
                query.taskId,
                query.cursor,
                50,
                query.anchorAttachmentId,
                query.beforeAttachmentId,
            )
        ensureCurrent()
        validatePage(query, page)
        return TaskAttachmentPage(
            CollectionPage(
                page.items.map(TaskAttachmentWire::toAttachment),
                page.nextCursor,
                page.collectionVersion,
                page.totalCount,
            ),
            page.isAnchoredWindow,
        )
    }

    private fun validateQuery(query: TaskAttachmentPageQuery) {
        require(query.workspaceId > 0 && query.taskId > 0)
        require((query.anchorAttachmentId ?: 1) > 0 && (query.beforeAttachmentId ?: 1) > 0)
        require(query.anchorAttachmentId == null || query.beforeAttachmentId == null)
        require(query.cursor == null || query.beforeAttachmentId == null)
    }

    private fun validatePage(
        query: TaskAttachmentPageQuery,
        page: CollectionPageWire<TaskAttachmentWire>,
    ) {
        require(page.collectionVersion.isNotBlank() && page.items.size <= 50)
        require(page.items.all { it.id > 0 && it.workspaceId == query.workspaceId && it.taskId == query.taskId && it.sizeBytes >= 0 })
        require(page.items.distinctBy { it.id }.size == page.items.size)
        if (query.cursor == null) require(requireNotNull(page.totalCount) >= page.items.size)
        validateProgress(query, page)
        validateSeek(query, page)
        if (query.collectionVersion != null && query.collectionVersion != page.collectionVersion) {
            throw AttachmentCollectionChangedException()
        }
    }

    private fun validateProgress(
        query: TaskAttachmentPageQuery,
        page: CollectionPageWire<TaskAttachmentWire>,
    ) {
        val cursor = page.nextCursor
        require(cursor == null || (cursor.isNotBlank() && cursor != query.cursor && page.items.isNotEmpty()))
    }

    private fun validateSeek(
        query: TaskAttachmentPageQuery,
        page: CollectionPageWire<TaskAttachmentWire>,
    ) {
        if (query.cursor == null && query.anchorAttachmentId != null) {
            require(page.isAnchoredWindow && page.items.firstOrNull()?.id == query.anchorAttachmentId)
        }
        if (query.beforeAttachmentId != null) {
            require(page.isAnchoredWindow && page.items.none { it.id == query.beforeAttachmentId })
        }
    }
}

internal class AttachmentCollectionChangedException : IllegalStateException("Attachments changed. Refresh to continue.")

private fun TaskAttachmentWire.toAttachment() =
    TaskAttachment(
        id = id,
        taskId = taskId,
        displayName = originalFileName.ifBlank { fileName },
        contentType = contentType,
        sizeBytes = sizeBytes,
        uploadState = uploadStatus,
        createdAt = createdAt,
        updatedAt = completedAt,
    )
