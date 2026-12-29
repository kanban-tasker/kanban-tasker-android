package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiExchangeRecovery
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult

internal fun AiExchangeRecovery.recoveryError(): AppError =
    if (state in setOf("processing", "response_persisted", "commit_pending", "release_pending")) {
        AppError.RateLimited(
            retryAfterMillis = (retryAfterMillis ?: 30_000).coerceAtLeast(30_000),
            message = "Kora is finishing the saved request. Check its status later; do not send it again.",
        )
    } else {
        AppError.Conflict(
            message =
                "This request needs review. Kora will not repeat the model or actions automatically. " +
                    "Check the conversation before starting another request.",
            code = "ai_exchange_requires_review",
        )
    }

internal fun SendAiMessageResult.mergeInto(previous: AiConversationDetail?): AiConversationDetail {
    if (!incremental || previous?.id != conversation.id) return conversation
    val messages = (previous.messages + conversation.messages).distinctBy { it.id }.sortedWith(compareBy({ it.createdAt }, { it.id }))
    return conversation.copy(messages = messages)
}
