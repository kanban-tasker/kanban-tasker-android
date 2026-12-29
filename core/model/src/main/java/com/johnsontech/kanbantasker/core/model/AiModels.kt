package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class AiConversationSummary(
    val id: Long,
    val workspaceId: Int,
    val boardId: Int? = null,
    val title: String,
    val createdAt: InstantValue,
    val updatedAt: InstantValue,
    val lastMessageAt: InstantValue,
)

@Serializable
data class AiConversationDetail(
    val id: Long,
    val workspaceId: Int,
    val boardId: Int? = null,
    val title: String,
    val createdAt: InstantValue,
    val updatedAt: InstantValue,
    val lastMessageAt: InstantValue,
    val messages: List<AiConversationMessage> = emptyList(),
)

@Serializable
data class AiConversationMessage(
    val id: Long,
    val conversationId: Long,
    val role: String,
    val content: String,
    val createdAt: InstantValue,
    val provider: String? = null,
    val model: String? = null,
    val inputTokens: Int? = null,
    val outputTokens: Int? = null,
    val totalTokens: Int? = null,
    val estimatedCredits: Int? = null,
    val chargedCredits: Int? = null,
    val clientMessageId: String? = null,
    val actions: List<AiConversationAction> = emptyList(),
)

@Serializable
data class AiConversationAction(
    val id: Long,
    val conversationMessageId: Long,
    val name: String,
    val description: String,
    val arguments: JsonElement? = null,
    val status: String,
    val resultContent: String? = null,
    val success: Boolean? = null,
    val isAutoApplied: Boolean = false,
    val createdAt: InstantValue,
    val appliedAt: InstantValue? = null,
)

@Serializable
data class SendAiMessageResult(
    val conversation: AiConversationDetail,
    val userMessage: AiConversationMessage,
    val assistantMessage: AiConversationMessage,
    val incremental: Boolean = false,
)

@Serializable
data class AiChatContextMessage(
    val role: String,
    val content: String,
)

data class AiMessageSendRequest(
    val workspaceId: Int,
    val conversationId: Long,
    val content: String,
    val boardId: Int?,
    val clientMessageId: String,
    val contextMessages: List<AiChatContextMessage>,
)

data class AiUsageQuoteRequest(
    val workspaceId: Int,
    val boardId: Int?,
    val messages: List<AiChatContextMessage>,
)

@Serializable
data class AiUsageQuote(
    val productCode: String,
    val accountId: String,
    val meterCode: String,
    val featureKey: String,
    val estimatedQuantity: Int,
    val availableQuantity: Int,
    val allowed: Boolean,
    val insufficientQuantity: Int,
    val breakdown: AiUsageQuoteBreakdown? = null,
)

@Serializable
data class AiUsageQuoteBreakdown(
    val baseCredits: Int,
    val freshInputTokens: Int,
    val cachedInputTokens: Int,
    val estimatedOutputTokens: Int,
    val cachedInputWeight: Double,
    val outputTokenWeight: Double,
    val weightedTokens: Int,
    val weightedTokenUnit: Int,
    val variableCredits: Int,
)

data class AiWorkspaceContext(
    val workspaceId: Int,
    val workspaceName: String,
    val boards: List<BoardSnapshot>,
    val authoritative: AiWorkspaceSnapshot? = null,
)
