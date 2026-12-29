package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiCollectionReadRepository
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationPageQuery
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.AiMessagePageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService

internal class AiCollectionDataSource(
    private val api: KanbanApiService,
    private val support: RepositorySupport,
) : AiCollectionReadRepository {
    private val paging = PagingCapabilitiesReader(api)
    private val history = AiHistoryReader(api)

    override suspend fun historyPage(
        workspaceId: Int,
        conversationId: Long,
        cursor: String?,
    ) = support.call { operation ->
        history.page(workspaceId, conversationId, AiMessagePageQuery(cursor), operation::ensureCurrent)
    }

    override suspend fun messageWindow(
        workspaceId: Int,
        conversationId: Long,
        query: AiMessagePageQuery,
        owner: CollectionOwner?,
    ) = support.call(expectedOwner = owner) { operation ->
        history.page(workspaceId, conversationId, query, operation::ensureCurrent)
    }

    override suspend fun quoteHistory(
        workspaceId: Int,
        conversationId: Long,
    ) = support.call { history.quoteHistory(workspaceId, conversationId) }

    override suspend fun page(
        workspaceId: Int,
        cursor: String?,
    ): Outcome<CollectionPage<AiConversationSummary>> = conversationWindow(workspaceId, AiConversationPageQuery(cursor), null)

    override suspend fun conversationWindow(
        workspaceId: Int,
        query: AiConversationPageQuery,
        owner: CollectionOwner?,
    ): Outcome<CollectionPage<AiConversationSummary>> =
        support.call(expectedOwner = owner) { operation ->
            check(paging.supports("ai-conversations")) { "Conversation collection support is unavailable." }
            requireConversationSeeks(query)
            operation.ensureCurrent()
            val page =
                api.aiConversationsPage(
                    workspaceId,
                    query.cursor,
                    query.pageSize,
                    query.anchorConversationId,
                    query.beforeConversationId,
                )
            operation.ensureCurrent()
            require(page.collectionVersion.isNotBlank())
            require(page.items.size <= query.pageSize && page.items.all { it.id > 0 && it.workspaceId == workspaceId })
            require(
                page.items
                    .map { it.id }
                    .distinct()
                    .size == page.items.size,
            )
            requireConversationWindow(page, query)
            val order = compareByDescending<AiConversationSummary> { it.lastMessageAt }.thenByDescending { it.id }
            require(page.items.zipWithNext().all { (left, right) -> order.compare(left, right) < 0 })
            require(page.items.none { it.id == query.beforeConversationId })
            CollectionPage(
                page.items,
                page.nextCursor,
                page.collectionVersion,
                page.totalCount,
            )
        }

    private suspend fun requireConversationSeeks(query: AiConversationPageQuery) {
        if (query.anchorConversationId != null) check(paging.supports("ai-conversation-anchors"))
        if (query.beforeConversationId != null) check(paging.supports("ai-conversation-before-anchors"))
    }

    override suspend fun pendingActionsPage(
        workspaceId: Int,
        conversationId: Long,
        owner: CollectionOwner?,
        cursor: String?,
    ): Outcome<CollectionPage<AiConversationAction>> =
        support.call(expectedOwner = owner) { operation ->
            check(paging.supports("ai-pending-actions"))
            operation.ensureCurrent()
            val page = api.aiPendingActionsPage(workspaceId, conversationId, cursor = cursor)
            operation.ensureCurrent()
            require(page.collectionVersion.isNotBlank() && page.items.size <= 50)
            require(page.items.all { it.id > 0 && it.isAutoApplied && it.status in setOf("pending", "executing", "execution_unknown") })
            require(
                page.items
                    .map { it.id }
                    .distinct()
                    .size == page.items.size,
            )
            require(cursor != null || page.totalCount != null)
            require(page.totalCount?.let { it >= page.items.size } != false)
            CollectionPage(page.items, page.nextCursor, page.collectionVersion, page.totalCount)
        }
}

private fun requireConversationWindow(
    page: CollectionPageWire<AiConversationSummary>,
    query: AiConversationPageQuery,
) {
    require(page.totalCount?.let { it >= page.items.size } != false)
    require(query.cursor != null || page.totalCount != null)
    require(query.anchorConversationId == null && query.beforeConversationId == null || page.isAnchoredWindow)
    require(
        query.cursor != null || query.anchorConversationId == null || page.items.firstOrNull()?.id == query.anchorConversationId,
    )
}
