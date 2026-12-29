package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.MicrosoftTodoRepository
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoImportOptions
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoSnapshot
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoStatus
import com.johnsontech.kanbantasker.core.model.MicrosoftTodoTask
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.MicrosoftTodoBulkImportRequest
import com.johnsontech.kanbantasker.core.network.MicrosoftTodoCompletionRequest
import com.johnsontech.kanbantasker.core.network.MicrosoftTodoTaskReference
import com.johnsontech.kanbantasker.core.network.ProviderConnectRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultMicrosoftTodoRepository
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : MicrosoftTodoRepository {
        private val mutableStatus = MutableStateFlow<MicrosoftTodoStatus?>(null)
        override val status: StateFlow<MicrosoftTodoStatus?> = mutableStatus.asStateFlow()

        override suspend fun refreshStatus(): Outcome<MicrosoftTodoStatus> =
            support.call {
                api.microsoftTodoStatus().also { mutableStatus.value = it }
            }

        override suspend fun authorizationUrl(returnUrl: String): Outcome<String> =
            support.call {
                api.microsoftTodoConnect(ProviderConnectRequest(returnUrl, clientKind = "android")).authorizeUrl
            }

        override suspend fun disconnect(): Outcome<Unit> =
            support.call {
                mutableStatus.value = api.microsoftTodoDisconnect()
            }

        override suspend fun refresh(): Outcome<MicrosoftTodoSnapshot> =
            support.call {
                api.microsoftTodoRefresh().also { refreshStatus() }
            }

        override suspend fun setCompletion(
            listId: String,
            taskId: String,
            completed: Boolean,
        ): Outcome<MicrosoftTodoTask> =
            support.call { api.microsoftTodoCompletion(listId, taskId, MicrosoftTodoCompletionRequest(completed)) }

        override suspend fun importOne(
            listId: String,
            taskId: String,
            options: MicrosoftTodoImportOptions,
        ): Outcome<KanbanTask> =
            support.call {
                api.microsoftTodoImportOne(listId, taskId, options)
            }

        override suspend fun import(
            tasks: List<Pair<String, String>>,
            options: MicrosoftTodoImportOptions,
        ): Outcome<Int> =
            support.call {
                api
                    .microsoftTodoImport(
                        MicrosoftTodoBulkImportRequest(
                            tasks = tasks.map { (listId, taskId) -> MicrosoftTodoTaskReference(listId, taskId) },
                            options = options,
                        ),
                    ).succeeded
            }
    }
