package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable

@Serializable
data class MicrosoftTodoStatus(
    val isAvailable: Boolean,
    val requiresMicrosoftSignIn: Boolean,
    val isConnected: Boolean? = null,
    val accountName: String = "",
    val message: String = "",
    val code: String? = null,
    val connectedAt: InstantValue? = null,
    val lastRefreshAt: InstantValue? = null,
)

@Serializable
data class MicrosoftTodoList(
    val id: Int? = null,
    val accountName: String? = null,
    val externalListId: String,
    val displayName: String,
    val isSelected: Boolean? = null,
    val lastRefreshedAt: InstantValue? = null,
)

@Serializable
data class MicrosoftTodoTask(
    val id: Int? = null,
    val accountName: String? = null,
    val externalListId: String,
    val externalListName: String,
    val externalTaskId: String,
    val eTag: String? = null,
    val title: String,
    val body: String? = null,
    val importance: String = "normal",
    val status: String = "notStarted",
    val categories: String? = null,
    val createdAt: InstantValue? = null,
    val lastModifiedAt: InstantValue? = null,
    val startAt: InstantValue? = null,
    val dueAt: InstantValue? = null,
    val reminderAt: InstantValue? = null,
    val isReminderOn: Boolean = false,
    val checklistCount: Int = 0,
    val completedChecklistCount: Int = 0,
    val lastRefreshedAt: InstantValue? = null,
)

@Serializable
data class MicrosoftTodoSnapshot(
    val accountName: String,
    val lists: List<MicrosoftTodoList>,
    val tasks: List<MicrosoftTodoTask>,
)

@Serializable
data class MicrosoftTodoImportOptions(
    val workspaceId: Int,
    val boardId: Int,
    val columnName: String,
    val priority: String,
    val mapImportantToHigh: Boolean = true,
    val preserveDates: Boolean = true,
)
