package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.AiChatContextMessage
import kotlinx.serialization.Serializable

@Serializable
data class AiQuoteContextWire(
    val messages: List<AiChatContextMessage>,
    val historyPolicy: String,
)
