package com.johnsontech.kanbantasker.core.database

import androidx.room.Entity

@Entity(
    tableName = "cached_documents",
    primaryKeys = ["environment", "accountId", "documentType", "workspaceKey", "documentKey"],
)
data class CachedDocumentEntity(
    val environment: String,
    val accountId: String,
    val workspaceKey: Int,
    val documentType: String,
    val documentKey: String,
    val ordinal: Int,
    val payload: String,
    val updatedAtEpochMillis: Long,
)

data class CacheScope(
    val environment: String,
    val accountId: String,
    val workspaceId: Int? = null,
) {
    val workspaceKey: Int get() = workspaceId ?: GLOBAL_WORKSPACE_KEY

    companion object {
        const val GLOBAL_WORKSPACE_KEY = -1
    }
}

enum class CachedDocumentType {
    WORKSPACE,
    BOARD,
    COLUMN,
    TASK,
    TAG,
    LIST,
    LIST_ITEM,
    AI_CONVERSATION,
    BOARD_SNAPSHOT,
}
