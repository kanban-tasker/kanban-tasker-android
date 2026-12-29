package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

@Serializable
data class Workspace(
    val id: Int,
    val name: String,
    val description: String = "",
    val slug: String = "",
    val role: String = "Owner",
    val createdAt: InstantValue? = null,
    val archivedAt: InstantValue? = null,
    val boardCount: Int = 0,
    val listCount: Int = 0,
)

@Serializable
data class WorkspaceDraft(
    val name: String,
    val description: String = "",
)

@Serializable
data class WorkspaceDeletionImpact(
    val workspaceId: Int,
    val workspaceName: String,
    val archivedAt: InstantValue? = null,
    val memberCount: Int = 0,
    val boardCount: Int = 0,
    val taskCount: Int = 0,
    val listCount: Int = 0,
    val listItemCount: Int = 0,
    val attachmentCount: Int = 0,
    val attachmentBytes: Long = 0,
    val aiConversationCount: Int = 0,
    val reminderCount: Int = 0,
)

@Serializable
data class WorkspaceExportJob(
    val id: String,
    val workspaceId: Int? = null,
    val status: String,
    val sizeBytes: Long = 0,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val createdAt: InstantValue,
    val completedAt: InstantValue? = null,
    val expiresAt: InstantValue,
)

@Serializable
data class WorkspaceExportDownloadLink(
    val url: String,
    val expiresAt: InstantValue,
    val fileName: String,
)
