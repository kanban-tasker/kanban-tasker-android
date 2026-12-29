package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccountDataCleaner
import com.johnsontech.kanbantasker.core.domain.AttachmentWorkScheduler
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultAccountDataCleaner
    @Inject
    constructor(
        private val cache: DocumentCache,
        private val environment: EnvironmentConfig,
        private val attachmentStore: AttachmentTransferStore,
        private val attachmentWorkScheduler: AttachmentWorkScheduler,
    ) : AccountDataCleaner {
        override suspend fun clear(accountId: Int) {
            cache.clearAccount(environment.name, accountId.toString())
            val transferIds =
                attachmentStore.jobs.value
                    .filter { it.environment == environment.name && it.accountId == accountId }
                    .map(AttachmentTransferJob::clientUploadId)
            transferIds.forEach { attachmentWorkScheduler.cancel(it) }
            attachmentStore.clearAccount(environment.name, accountId)
        }

        override suspend fun clearEnvironment() {
            cache.clearEnvironment(environment.name)
            attachmentStore.clearEnvironment(environment.name).forEach { clientUploadId ->
                attachmentWorkScheduler.cancel(clientUploadId)
            }
        }
    }
