package com.johnsontech.kanbantasker.core.model

/** A null repository result means an explicitly older server, not an unavailable dependency. */
data class AiExchangeRecovery(
    val state: String,
    val retryAfterMillis: Long?,
    val result: SendAiMessageResult?,
)
