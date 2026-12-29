package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.ListConversionRecoveryStore
import com.johnsontech.kanbantasker.core.domain.ListConversionRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.ListConversionOperation
import com.johnsontech.kanbantasker.core.model.ListConversionOutcome
import com.johnsontech.kanbantasker.core.model.ListConversionRecovery
import com.johnsontech.kanbantasker.core.model.ListItemConversion
import com.johnsontech.kanbantasker.core.network.ConvertListItemRequest
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultListConversionRepository
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val support: RepositorySupport,
        private val store: ListConversionRecoveryStore,
        private val environment: EnvironmentConfig,
    ) : ListConversionRepository {
        private val backend = environment.apiBaseUrl.trimEnd('/')
        private val capabilities = PagingCapabilitiesReader(api)

        override suspend fun pending(
            owner: CollectionOwner,
            workspaceId: Int,
            listId: Int,
            itemId: Int,
        ): Outcome<ListConversionRecovery?> =
            support
                .call(expectedOwner = owner) {
                    require(listOf(workspaceId, listId, itemId).all { id -> id > 0 })
                    store.read(backend, owner.environment, owner.accountId).firstOrNull {
                        it.workspaceId == workspaceId && it.listId == listId && it.itemId == itemId
                    }
                }.storageFailure()

        override suspend fun submit(
            owner: CollectionOwner,
            conversion: ListItemConversion,
        ): Outcome<KanbanTask> {
            val ready =
                support.call(expectedOwner = owner) {
                    capabilities.supportsOptional("list-item-exact-conversion") &&
                        capabilities.supportsOptional("list-item-conversion-recovery")
                }
            if (ready is Outcome.Failure) return ready
            if (ready !is Outcome.Success ||
                !ready.value
            ) {
                return Outcome.Failure(
                    AppError.FeatureDenied("This server needs conversion recovery support before converting an item."),
                )
            }
            return support.call(expectedOwner = owner) { operation ->
                val recovery = recovery(owner, conversion)
                store.prepare(recovery)
                operation.ensureCurrent()
                val task =
                    api.convertListItem(
                        conversion.workspaceId,
                        conversion.listId,
                        conversion.itemId,
                        ConvertListItemRequest(conversion.boardId, conversion.columnName, recovery.columnId, recovery.operationId),
                    )
                require(
                    task.id > 0 &&
                        task.boardId == conversion.boardId &&
                        (task.workspaceId == null || task.workspaceId == conversion.workspaceId),
                )
                operation.ensureCurrent()
                store.resolve(recovery)
                task
            }
        }

        override suspend fun status(
            owner: CollectionOwner,
            recovery: ListConversionRecovery,
        ): Outcome<ListConversionOperation> =
            support.call(expectedOwner = owner) { operation ->
                require(recovery.backend == backend && recovery.environment == owner.environment && recovery.accountId == owner.accountId)
                require(store.read(backend, owner.environment, owner.accountId).any { it == recovery })
                val response = api.listConversionOperation(recovery.workspaceId, recovery.listId, recovery.itemId, recovery.operationId)
                val result = conversionOperation(response, recovery.operationId)
                operation.ensureCurrent()
                if (result.outcome == ListConversionOutcome.COMPLETED) store.resolve(recovery)
                result
            }

        private fun recovery(
            owner: CollectionOwner,
            conversion: ListItemConversion,
        ): ListConversionRecovery {
            require(listOf(conversion.workspaceId, conversion.listId, conversion.itemId, conversion.boardId).all { it > 0 })
            require(conversion.operationId == null) { "A new request cannot reuse another conversion identity." }
            val column = requireNotNull(conversion.expectedColumnId).also { require(it > 0) }
            return ListConversionRecovery(
                UUID.randomUUID().toString(),
                backend,
                owner.environment,
                owner.accountId,
                conversion.workspaceId,
                conversion.listId,
                conversion.itemId,
                conversion.boardId,
                column,
                System.currentTimeMillis(),
            )
        }
    }

private fun <T> Outcome<T>.storageFailure(): Outcome<T> =
    if (this is Outcome.Failure && error is AppError.Unexpected) {
        Outcome.Failure(AppError.Storage("Conversion recovery could not be read. Keep this installation and contact support."))
    } else {
        this
    }
