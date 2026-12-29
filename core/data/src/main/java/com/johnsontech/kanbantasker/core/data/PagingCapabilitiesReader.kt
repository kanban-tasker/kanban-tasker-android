package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import retrofit2.HttpException

internal class PagingCapabilitiesReader(
    private val api: KanbanApiService,
) {
    suspend fun supports(vararg collections: String): Boolean = supports(collections.asList())

    suspend fun supports(collections: Collection<String>): Boolean {
        val capabilities = checkNotNull(validated()) { "The required paging contract is not available on this server." }
        check(collections.all { it in capabilities.collections }) { "Paged collection is not available on this server." }
        return true
    }

    suspend fun supportsOptional(collection: String): Boolean = validated()?.collections?.contains(collection) == true

    private suspend fun validated(): PagingCapabilitiesWire? =
        read()?.also {
            check(it.version == 1 && it.defaultPageSize == 50 && it.maxPageSize == 100) { "Unsupported paging contract." }
        }

    private suspend fun read(): PagingCapabilitiesWire? =
        try {
            api.pagingCapabilities()
        } catch (error: HttpException) {
            if (error.code() != 404 && error.code() != 405) throw error
            error.response()?.errorBody()?.close()
            null
        }
}
