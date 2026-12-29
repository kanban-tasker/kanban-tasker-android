package com.johnsontech.kanbantasker.core.model

/** Read-only model context, deliberately separate from editable board/task models. */
data class AiWorkspaceSnapshot(
    val boards: List<ContextBoard>,
    val tasks: List<ContextTask>,
    val activeTaskCount: Long,
) {
    data class ContextBoard(
        val id: Int,
        val name: String,
        val columns: List<String>,
    )

    data class ContextTask(
        val id: Int,
        val boardId: Int,
        val title: String,
        val category: String,
        val priority: Priority,
        val dueAt: InstantValue?,
        val tags: String,
        val activityEntries: List<TaskActivityEntry>,
    )
}
