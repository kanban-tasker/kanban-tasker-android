package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.KanbanTask

internal data class KoraTaskLink(
    val workspaceId: Int,
    val taskId: Int,
    // Validate the portable link's board hint, but resolve the task's current board through the API.
    val boardId: Int,
) {
    fun matches(task: KanbanTask): Boolean =
        task.id == taskId && task.boardId > 0 && (task.workspaceId == null || task.workspaceId == workspaceId)

    companion object {
        private val pattern = Regex("/boards\\?workspaceId=([1-9][0-9]*)&taskId=([1-9][0-9]*)&boardId=([1-9][0-9]*)")

        fun parse(value: String): KoraTaskLink? {
            val match = pattern.matchEntire(value) ?: return null
            val ids = match.groupValues.drop(1).mapNotNull(String::toIntOrNull)
            if (ids.size != 3) return null
            return KoraTaskLink(ids[0], ids[1], ids[2])
        }
    }
}

internal fun AiConversationMessage.authorizesTaskLink(uri: String): Boolean =
    role.equals("assistant", true) &&
        actions.any {
            it.conversationMessageId == id &&
                it.name == "search_tasks" &&
                it.status.equals("applied", true) &&
                it.success == true &&
                it.resultContent?.let(::safeMarkdownLinks)?.contains(uri) == true
        }
