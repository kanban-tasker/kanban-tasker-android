package com.johnsontech.kanbantasker.core.network

import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import kotlinx.serialization.Serializable

@Serializable
data class AiWorkspaceContextWire(
    val workspaceId: Int,
    val workspaceName: String,
    val profile: String,
    val collectionVersion: String,
    val activeTaskCount: Long,
    val boards: List<ContextBoard>,
    val tasks: List<ContextTask>,
) {
    @Serializable
    data class ContextBoard(
        val id: Int,
        val name: String,
        val columns: List<ContextColumn>,
    )

    @Serializable
    data class ContextColumn(
        val id: Int,
        val columnName: String,
        val position: Int,
    )

    @Serializable
    data class ContextTask(
        val id: Int,
        val boardId: Int,
        val title: String,
        val category: String,
        val colorKey: String,
        val dueAt: InstantValue? = null,
        val tags: String,
        val activityEntries: List<TaskActivityEntry>,
    )
}
