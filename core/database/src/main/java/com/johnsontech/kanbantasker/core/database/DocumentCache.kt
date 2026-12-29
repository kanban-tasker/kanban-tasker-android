package com.johnsontech.kanbantasker.core.database

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import javax.inject.Inject

class DocumentCache
    @Inject
    constructor(
        private val database: KanbanDatabase,
    ) {
        private val json =
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
                encodeDefaults = false
            }

        fun <T> observe(
            scope: CacheScope,
            type: CachedDocumentType,
            serializer: KSerializer<T>,
        ): Flow<List<T>> =
            database
                .cachedDocumentDao()
                .observe(scope.environment, scope.accountId, scope.workspaceKey, type.name)
                .map { rows -> rows.mapNotNull { row -> runCatching { json.decodeFromString(serializer, row.payload) }.getOrNull() } }

        /** Observe one retained detail without decoding historical collection entries. */
        fun <T> observeKey(
            scope: CacheScope,
            type: CachedDocumentType,
            serializer: KSerializer<T>,
            key: String,
        ): Flow<List<T>> =
            database
                .cachedDocumentDao()
                .observeKey(scope.environment, scope.accountId, scope.workspaceKey, type.name, key)
                .map { row ->
                    listOfNotNull(row?.let { runCatching { json.decodeFromString(serializer, it.payload) }.getOrNull() })
                }

        suspend fun <T> replace(
            scope: CacheScope,
            type: CachedDocumentType,
            values: List<T>,
            serializer: KSerializer<T>,
            key: (T) -> String,
        ) {
            database.withTransaction {
                val dao = database.cachedDocumentDao()
                dao.deleteType(scope.environment, scope.accountId, scope.workspaceKey, type.name)
                if (values.isNotEmpty()) {
                    val now = System.currentTimeMillis()
                    dao.upsert(
                        values.mapIndexed { index, value ->
                            CachedDocumentEntity(
                                environment = scope.environment,
                                accountId = scope.accountId,
                                workspaceKey = scope.workspaceKey,
                                documentType = type.name,
                                documentKey = key(value),
                                ordinal = index,
                                payload = json.encodeToString(serializer, value),
                                updatedAtEpochMillis = now,
                            )
                        },
                    )
                }
            }
        }

        /** Cache one complete detail without reading or replacing unrelated collection entries. */
        suspend fun <T> put(
            scope: CacheScope,
            type: CachedDocumentType,
            value: T,
            serializer: KSerializer<T>,
            key: String,
        ) {
            database.withTransaction {
                val dao = database.cachedDocumentDao()
                val ordinal = dao.ordinal(scope.environment, scope.accountId, scope.workspaceKey, type.name, key) ?: Int.MAX_VALUE
                dao.upsert(
                    listOf(
                        CachedDocumentEntity(
                            environment = scope.environment,
                            accountId = scope.accountId,
                            workspaceKey = scope.workspaceKey,
                            documentType = type.name,
                            documentKey = key,
                            ordinal = ordinal,
                            payload = json.encodeToString(serializer, value),
                            updatedAtEpochMillis = System.currentTimeMillis(),
                        ),
                    ),
                )
            }
        }

        suspend fun clearAccount(
            environment: String,
            accountId: String,
        ) {
            database.cachedDocumentDao().clearAccount(environment, accountId)
        }

        suspend fun clearAccountType(
            environment: String,
            accountId: String,
            type: CachedDocumentType,
        ) {
            database.cachedDocumentDao().clearAccountType(environment, accountId, type.name)
        }

        suspend fun clear(
            scope: CacheScope,
            type: CachedDocumentType,
        ) {
            database
                .cachedDocumentDao()
                .deleteType(scope.environment, scope.accountId, scope.workspaceKey, type.name)
        }

        suspend fun clearEnvironment(environment: String) {
            database.cachedDocumentDao().clearEnvironment(environment)
        }
    }
