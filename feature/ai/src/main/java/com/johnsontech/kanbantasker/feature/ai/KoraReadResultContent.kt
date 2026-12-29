package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationMessage

internal fun AiConversationAction.hasDisplayableReadResult(): Boolean =
    (name == "search_tasks" || name == "list_boards") && hasCompletedResult()

private fun AiConversationAction.hasCompletedResult(): Boolean =
    (status.equals("applied", true) || status.equals("failed", true)) && !resultContent.isNullOrBlank()

internal fun AiConversationMessage.displayContent(): String {
    if (!role.equals("assistant", true)) return content
    val completed = actions.filter { it.hasCompletedResult() }
    if (completed.none { it.name == "search_tasks" || it.name == "list_boards" }) return content
    val results =
        completed
            .mapNotNull { it.resultContent?.takeIf(String::isNotBlank) }
            .distinct()
    return if (results.isEmpty()) content else results.joinToString("\n\n")
}
