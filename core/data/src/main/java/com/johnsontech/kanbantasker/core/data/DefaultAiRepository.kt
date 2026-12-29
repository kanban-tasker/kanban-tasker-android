package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.domain.AiCollectionReadRepository
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.AiMessageSendRequest
import com.johnsontech.kanbantasker.core.model.AiUsageQuote
import com.johnsontech.kanbantasker.core.model.AiUsageQuoteRequest
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AiConversationContextMessage
import com.johnsontech.kanbantasker.core.network.AiUsageQuoteWireRequest
import com.johnsontech.kanbantasker.core.network.CreateAiConversationRequest
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.SendAiConversationMessageRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@Singleton
class DefaultAiRepository
    @Inject
    constructor(
        private val accessRepository: AccessRepository,
        private val sessionRepository: SessionRepository,
        private val api: KanbanApiService,
        private val cache: DocumentCache,
        private val support: RepositorySupport,
        private val regionalAvailability: AiAvailabilityRepository,
    ) : AiRepository,
        AiCollectionReadRepository by AiCollectionDataSource(api, support) {
        private val exchanges = AiExchangeReader(api)

        override suspend fun availability() = regionalAvailability.check()

        override suspend fun recoverExchange(
            workspaceId: Int,
            conversationId: Long,
            clientMessageId: String,
        ) = support.call { exchanges.recover(workspaceId, conversationId, clientMessageId) }

        override val collectionOwner: Flow<CollectionOwner?> =
            combine(sessionRepository.state, accessRepository.state) { session, access ->
                val user = (session as? SessionState.Authenticated)?.user
                if (user == null || access !is AccessState.Granted) {
                    null
                } else {
                    CollectionOwner(
                        support.scopeFor(user.id).environment,
                        user.id,
                        sessionRepository.generation,
                        accessRepository.generation,
                    )
                }
            }.distinctUntilChanged()

        override fun conversations(workspaceId: Int): Flow<List<AiConversationSummary>> =
            combine(sessionRepository.state, accessRepository.state, ::Pair).flatMapLatest { (session, access) ->
                val user = (session as? SessionState.Authenticated)?.user
                val scope = user?.let { support.scopeFor(it.id, workspaceId) }
                if (access !is AccessState.Granted || scope == null) {
                    flowOf(emptyList())
                } else {
                    cache.observe(scope, CachedDocumentType.AI_CONVERSATION, AiConversationSummary.serializer())
                }
            }

        override suspend fun refresh(workspaceId: Int): Outcome<List<AiConversationSummary>> =
            support.call { operation ->
                val values =
                    readCompleteCollection(
                        operation::ensureCurrent,
                        { cursor -> api.aiConversationsPage(workspaceId, cursor, 100) },
                    )
                operation.ensureCurrent()
                cache.replace(
                    operation.scope(workspaceId),
                    CachedDocumentType.AI_CONVERSATION,
                    values,
                    AiConversationSummary.serializer(),
                ) { it.id.toString() }
                values
            }

        override suspend fun create(
            workspaceId: Int,
            boardId: Int?,
            title: String?,
        ): Outcome<AiConversationDetail> =
            support.callMutationThenBestEffortRefresh(
                mutation = { api.createAiConversation(workspaceId, CreateAiConversationRequest(boardId, title)) },
                refresh = { operation, _ -> cache.clear(operation.scope(workspaceId), CachedDocumentType.AI_CONVERSATION) },
            )

        override suspend fun load(
            workspaceId: Int,
            conversationId: Long,
        ): Outcome<AiConversationDetail> = support.call { api.aiConversation(workspaceId, conversationId) }

        override suspend fun send(request: AiMessageSendRequest): Outcome<SendAiMessageResult> {
            var acknowledged: SendAiMessageResult? = null
            val result =
                runCatching {
                    support.callMutationThenBestEffortRefresh(
                        mutation = { operation ->
                            exchanges
                                .send(
                                    request.workspaceId,
                                    request.conversationId,
                                    SendAiConversationMessageRequest(
                                        content = request.content,
                                        clientMessageId = request.clientMessageId,
                                        boardId = request.boardId,
                                        contextMessages = request.contextMessages.map { AiConversationContextMessage(it.role, it.content) },
                                    ),
                                    operation::ensureCurrent,
                                ).also { acknowledged = it }
                        },
                        refresh = { operation, _ -> cache.clear(operation.scope(request.workspaceId), CachedDocumentType.AI_CONVERSATION) },
                    )
                }
            // A validated exchange receipt belongs to the original request, not a later UI owner.
            return acknowledged?.let { Outcome.Success(it) } ?: result.getOrThrow()
        }

        override suspend fun quote(request: AiUsageQuoteRequest): Outcome<AiUsageQuote> =
            support.call {
                api.quoteAiUsage(
                    AiUsageQuoteWireRequest(
                        messages = request.messages.map { AiConversationContextMessage(it.role, it.content) },
                        workspaceId = request.workspaceId.toString(),
                        boardId = request.boardId?.toString(),
                    ),
                )
            }

        override suspend fun executeAction(
            workspaceId: Int,
            conversationId: Long,
            actionId: Long,
        ): Outcome<AiConversationAction> = support.call { api.executeAiAction(workspaceId, conversationId, actionId).action }

        override suspend fun delete(
            workspaceId: Int,
            conversationId: Long,
        ): Outcome<Unit> =
            support.callMutationThenBestEffortRefresh(
                mutation = {
                    api.deleteAiConversation(workspaceId, conversationId)
                    Unit
                },
                refresh = { operation, _ -> cache.clear(operation.scope(workspaceId), CachedDocumentType.AI_CONVERSATION) },
            )

        override suspend fun deleteAll(): Outcome<Unit> =
            support.call { operation ->
                api.deleteAllAiConversations()
                cache.clearAccountType(
                    environment = operation.scope().environment,
                    accountId = operation.accountId.toString(),
                    type = CachedDocumentType.AI_CONVERSATION,
                )
            }
    }
