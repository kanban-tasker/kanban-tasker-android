package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import kotlinx.serialization.Serializable

@Serializable
data class AiExchangeResultWire(
    val conversation: AiConversationSummary,
    val userMessage: AiConversationMessage,
    val assistantMessage: AiConversationMessage,
)

@Serializable
data class AiExchangeStatusWire(
    val state: String,
    val failureCode: String = "",
    val retryAfterSeconds: Int? = null,
    val result: AiExchangeResultWire? = null,
)
