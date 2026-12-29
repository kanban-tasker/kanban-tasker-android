package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiExchangeRecovery
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import com.johnsontech.kanbantasker.core.network.AiExchangeResultWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.SendAiConversationMessageRequest

internal class AiExchangeReader(
    private val api: KanbanApiService,
) {
    private val capabilities = PagingCapabilitiesReader(api)

    suspend fun send(
        workspaceId: Int,
        conversationId: Long,
        request: SendAiConversationMessageRequest,
        ensureCurrent: () -> Unit = {},
    ): SendAiMessageResult {
        capabilities.supports("ai-exchanges")
        ensureCurrent()
        return api.sendAiExchange(workspaceId, conversationId, request).toResult(workspaceId, conversationId, request.clientMessageId)
    }

    suspend fun recover(
        workspaceId: Int,
        conversationId: Long,
        clientMessageId: String,
    ): AiExchangeRecovery? {
        capabilities.supports("ai-exchanges")
        val status = api.aiExchangeStatus(workspaceId, conversationId, clientMessageId)
        val result = status.result?.toResult(workspaceId, conversationId, clientMessageId)
        return AiExchangeRecovery(status.state, status.retryAfterSeconds?.toLong()?.times(1000), result)
    }
}

private fun AiExchangeResultWire.toResult(
    workspaceId: Int,
    conversationId: Long,
    clientMessageId: String,
): SendAiMessageResult {
    require(conversation.id == conversationId && conversation.workspaceId == workspaceId)
    require(userMessage.id > 0 && assistantMessage.id > 0 && userMessage.id != assistantMessage.id)
    require(userMessage.conversationId == conversationId && assistantMessage.conversationId == conversationId)
    require(userMessage.role == "user" && assistantMessage.role == "assistant")
    require(userMessage.clientMessageId == clientMessageId)
    require(userMessage.actions.all { it.id > 0 && it.conversationMessageId == userMessage.id })
    require(assistantMessage.actions.all { it.id > 0 && it.conversationMessageId == assistantMessage.id })
    val summary = conversation
    val detail =
        AiConversationDetail(
            summary.id,
            summary.workspaceId,
            summary.boardId,
            summary.title,
            summary.createdAt,
            summary.updatedAt,
            summary.lastMessageAt,
            listOf(userMessage, assistantMessage),
        )
    return SendAiMessageResult(detail, userMessage, assistantMessage, incremental = true)
}
