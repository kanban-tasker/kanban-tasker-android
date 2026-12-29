package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.model.AiChatContextMessage
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import java.security.MessageDigest
import java.time.Clock

internal data class PreparedKoraRequest(
    val key: String,
    val contextMessage: AiChatContextMessage,
    val quoteMessages: List<AiChatContextMessage>,
)

internal object KoraRequestPolicy {
    fun prepare(
        context: AiWorkspaceContext,
        conversation: AiConversationDetail?,
        boardId: Int?,
        content: String,
        authoritativeHistory: List<AiChatContextMessage>? = null,
    ): PreparedKoraRequest {
        val contextMessage = AiChatContextMessage("system", KoraWorkspaceContextBuilder.build(context, boardId))
        val history =
            conversation
                ?.messages
                .orEmpty()
                .filter { it.role.equals("user", true) || it.role.equals("assistant", true) }
                .map { AiChatContextMessage(it.role.lowercase(), it.content) }
        val quoteMessages = listOf(contextMessage) + (authoritativeHistory ?: history) + AiChatContextMessage("user", content)
        return PreparedKoraRequest(
            key = quoteKey(context.workspaceId, boardId, quoteMessages),
            contextMessage = contextMessage,
            quoteMessages = quoteMessages,
        )
    }

    private fun quoteKey(
        workspaceId: Int,
        boardId: Int?,
        messages: List<AiChatContextMessage>,
    ): String {
        val canonical =
            buildString {
                append(workspaceId).append('|').append(boardId ?: "all")
                messages.forEach { message ->
                    append('\u001e').append(message.role).append('\u001f').append(message.content)
                }
            }
        return MessageDigest
            .getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }
}

internal object KoraWorkspaceContextBuilder {
    fun build(
        context: AiWorkspaceContext,
        boardId: Int?,
        clock: Clock = Clock.systemDefaultZone(),
    ): String {
        val snapshot = context.modelSnapshot()
        val activeTasks = snapshot.tasks
        val boardLines =
            snapshot.boards.map { board ->
                val columns = board.columns.joinToString(", ")
                "- Board ${board.id}: ${clean(board.name)}; columns: ${columns.ifBlank { "none" }}"
            }
        val taskLines =
            activeTasks.map { task ->
                val board = snapshot.boards.first { it.id == task.boardId }
                "- Task ${task.id}: ${clean(task.title).ifBlank { "Untitled task" }}; " +
                    "board=${clean(board.name)}; column=${clean(task.category)}; " +
                    "priority=${task.priority.wireValue}; due=${task.dueAt ?: "none"}; " +
                    "tags=${clean(task.tags)}"
            }
        val activityLines =
            activeTasks
                .flatMap { task ->
                    task.activityEntries
                        .sortedByDescending { it.createdAt }
                        .take(ACTIVITY_PER_TASK)
                        .map { entry -> entry.createdAt to "- Task ${task.id}: ${clean(entry.body).take(MAX_ACTIVITY_LENGTH)}" }
                }.sortedByDescending { it.first }
                .take(MAX_ACTIVITY)
                .map { it.second }
        return buildString {
            appendLine("Current Kanban Tasker workspace snapshot for answering the user.")
            appendLine(KoraCalendarContext.describe(clock))
            appendLine("Workspace: ${clean(context.workspaceName)} (id ${context.workspaceId}).")
            appendLine(boardId?.let { "Context is limited to board id $it." } ?: "Context includes all active boards.")
            appendLine("Boards:")
            appendLine(boardLines.ifEmpty { listOf("- No boards loaded.") }.joinToString("\n"))
            appendLine("Active tasks:")
            appendLine(taskLines.ifEmpty { listOf("- No active tasks loaded.") }.joinToString("\n"))
            appendLine("Recent task activity:")
            appendLine(activityLines.ifEmpty { listOf("- No recent task activity loaded.") }.joinToString("\n"))
            append("Use Kanban actions only when the requested target and change are clear.")
        }
    }

    private fun clean(value: String): String = value.replace(Regex("\\s+"), " ").trim()

    private const val MAX_ACTIVITY = 30
    private const val ACTIVITY_PER_TASK = 3
    private const val MAX_ACTIVITY_LENGTH = 200
}

internal object KoraLinkPolicy {
    fun isSafe(uri: String): Boolean =
        KoraTaskLink.parse(uri) != null ||
            runCatching {
                java.net
                    .URI(uri)
                    .scheme
                    ?.lowercase()
            }.getOrNull() in setOf("http", "https", "mailto")
}
