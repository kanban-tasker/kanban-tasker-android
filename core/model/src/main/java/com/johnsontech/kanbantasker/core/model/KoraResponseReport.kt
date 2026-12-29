package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

/** A bounded, user-reviewable excerpt of one response, never the entire chat. */
@Serializable
data class KoraResponseReport(
    val accountId: Int,
    val workspaceId: Int,
    val conversationId: Long,
    val messageId: Long,
    val excerpt: String,
) {
    val key: String get() = "$accountId:$workspaceId:$conversationId:$messageId"

    fun feedbackMessage(): String =
        "Report a Kora response\n" +
            "Workspace: $workspaceId; chat: $conversationId; response: $messageId\n\n" +
            "Reason for reporting:\n\n" +
            "Response excerpt (review and remove any private information):\n${excerpt.take(MAX_EXCERPT)}" +
            if (excerpt.length > MAX_EXCERPT) "\n[Excerpt shortened]" else ""

    companion object {
        const val MAX_EXCERPT = 4000
    }
}
