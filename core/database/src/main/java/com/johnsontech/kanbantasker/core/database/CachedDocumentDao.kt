package com.johnsontech.kanbantasker.core.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CachedDocumentDao {
    @Query(
        "SELECT * FROM cached_documents WHERE environment = :environment AND accountId = :accountId " +
            "AND workspaceKey = :workspaceKey AND documentType = :documentType AND documentKey = :documentKey",
    )
    fun observeKey(
        environment: String,
        accountId: String,
        workspaceKey: Int,
        documentType: String,
        documentKey: String,
    ): Flow<CachedDocumentEntity?>

    @Query(
        "SELECT ordinal FROM cached_documents WHERE environment = :environment AND accountId = :accountId " +
            "AND workspaceKey = :workspaceKey AND documentType = :documentType AND documentKey = :documentKey",
    )
    suspend fun ordinal(
        environment: String,
        accountId: String,
        workspaceKey: Int,
        documentType: String,
        documentKey: String,
    ): Int?

    @Query(
        """
        SELECT * FROM cached_documents
        WHERE environment = :environment
          AND accountId = :accountId
          AND workspaceKey = :workspaceKey
          AND documentType = :documentType
        ORDER BY ordinal ASC, documentKey ASC
        """,
    )
    fun observe(
        environment: String,
        accountId: String,
        workspaceKey: Int,
        documentType: String,
    ): Flow<List<CachedDocumentEntity>>

    @Query(
        """
        SELECT * FROM cached_documents
        WHERE environment = :environment
          AND accountId = :accountId
          AND workspaceKey = :workspaceKey
          AND documentType = :documentType
        ORDER BY ordinal ASC, documentKey ASC
        """,
    )
    suspend fun get(
        environment: String,
        accountId: String,
        workspaceKey: Int,
        documentType: String,
    ): List<CachedDocumentEntity>

    @Upsert
    suspend fun upsert(documents: List<CachedDocumentEntity>)

    @Query(
        """
        DELETE FROM cached_documents
        WHERE environment = :environment
          AND accountId = :accountId
          AND workspaceKey = :workspaceKey
          AND documentType = :documentType
        """,
    )
    suspend fun deleteType(
        environment: String,
        accountId: String,
        workspaceKey: Int,
        documentType: String,
    )

    @Query("DELETE FROM cached_documents WHERE environment = :environment AND accountId = :accountId")
    suspend fun clearAccount(
        environment: String,
        accountId: String,
    )

    @Query(
        """
        DELETE FROM cached_documents
        WHERE environment = :environment
          AND accountId = :accountId
          AND documentType = :documentType
        """,
    )
    suspend fun clearAccountType(
        environment: String,
        accountId: String,
        documentType: String,
    )

    @Query("DELETE FROM cached_documents WHERE environment = :environment")
    suspend fun clearEnvironment(environment: String)

    @Query("DELETE FROM cached_documents")
    suspend fun clearAll()
}
