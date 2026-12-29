package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AiChatContextMessage
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiHistoryPage
import com.johnsontech.kanbantasker.core.model.AiMessagePageQuery
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class AiHistoryReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun page(
        workspaceId: Int,
        conversationId: Long,
        cursor: String?,
    ): AiHistoryPage = page(workspaceId, conversationId, AiMessagePageQuery(cursor))

    suspend fun page(
        workspaceId: Int,
        conversationId: Long,
        query: AiMessagePageQuery,
        ensureCurrent: () -> Unit = {},
    ): AiHistoryPage {
        check(capabilities.supports("ai-messages"))
        requireSeeks(query)
        ensureCurrent()
        val summary = api.aiConversationSummary(workspaceId, conversationId)
        ensureCurrent()
        require(summary.id == conversationId && summary.workspaceId == workspaceId)
        val page =
            api.aiMessagesPage(
                workspaceId,
                conversationId,
                query.cursor,
                query.pageSize,
                query.anchorMessageId,
                query.beforeMessageId,
            )
        ensureCurrent()
        require(page.collectionVersion.isNotBlank())
        require(page.items.size <= query.pageSize && page.items.all { it.id > 0 && it.conversationId == conversationId })
        require(
            page.items
                .map { it.id }
                .distinct()
                .size == page.items.size,
        )
        require(page.totalCount?.let { it >= page.items.size } != false)
        requireMessageSeek(page, query)
        val order =
            compareByDescending<com.johnsontech.kanbantasker.core.model.AiConversationMessage> {
                it.createdAt
            }.thenByDescending { it.id }
        require(page.items.zipWithNext().all { (left, right) -> order.compare(left, right) < 0 })
        require(page.items.none { it.id == query.beforeMessageId })
        val detail =
            AiConversationDetail(
                summary.id,
                summary.workspaceId,
                summary.boardId,
                summary.title,
                summary.createdAt,
                summary.updatedAt,
                summary.lastMessageAt,
                page.items.sortedWith(compareBy({ it.createdAt }, { it.id })),
            )
        return AiHistoryPage(detail, CollectionPage(page.items, page.nextCursor, page.collectionVersion, page.totalCount))
    }

    private suspend fun requireSeeks(query: AiMessagePageQuery) {
        if (query.anchorMessageId != null) check(capabilities.supports("ai-message-anchors"))
        if (query.beforeMessageId != null) check(capabilities.supports("ai-message-before-anchors"))
    }

    suspend fun quoteHistory(
        workspaceId: Int,
        conversationId: Long,
    ): List<AiChatContextMessage> {
        capabilities.supports("ai-messages")
        val context = api.aiQuoteContext(workspaceId, conversationId)
        require(context.historyPolicy == "first-80-created-at-id-v1")
        return context.messages
    }
}

private fun requireMessageSeek(
    page: CollectionPageWire<AiConversationMessage>,
    query: AiMessagePageQuery,
) {
    require(query.cursor != null || page.totalCount != null)
    require(query.anchorMessageId == null && query.beforeMessageId == null || page.isAnchoredWindow)
    require(query.cursor != null || query.anchorMessageId == null || page.items.firstOrNull()?.id == query.anchorMessageId)
}
