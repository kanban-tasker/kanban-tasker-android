package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiExchangeRecovery
import com.johnsontech.kanbantasker.core.model.AiHistoryPage
import com.johnsontech.kanbantasker.core.model.AiMessagePageQuery
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class KoraMessagePaging(
    private val repository: AiRepository,
    private val current: () -> KoraUiState,
    private val publish: (KoraUiState) -> Unit,
    private val recovered: (SendAiMessageResult) -> Unit = {},
    private val failed: (Long, AppError) -> Unit,
) {
    private val window = KoraHistoryWindow(AiConversationMessage::id)
    private val readGate = Mutex()

    fun reset() = window.reset()

    fun observe(viewport: KoraHistoryViewport) = window.observe(viewport)

    suspend fun load(
        workspaceId: Int,
        conversationId: Long,
        cursor: String?,
        owns: () -> Boolean,
        loaded: (AiConversationDetail) -> Unit,
    ) = loadOwned(KoraMessageRead(workspaceId, conversationId, null, owns, loaded), cursor)

    suspend fun loadOwned(
        request: KoraMessageRead,
        cursor: String?,
        newest: Boolean = false,
    ) {
        val direction =
            when {
                newest -> KoraHistoryDirection.NEWEST
                cursor != null -> KoraHistoryDirection.OLDER
                else -> window.refreshDirection()
            }
        read(request, direction)
    }

    suspend fun newest(
        workspaceId: Int,
        conversationId: Long,
        owner: CollectionOwner?,
        owns: () -> Boolean,
        loaded: (AiConversationDetail) -> Unit,
    ) = read(KoraMessageRead(workspaceId, conversationId, owner, owns, loaded), KoraHistoryDirection.NEWEST)

    suspend fun newer(
        workspaceId: Int,
        conversationId: Long,
        owner: CollectionOwner?,
        owns: () -> Boolean,
        loaded: (AiConversationDetail) -> Unit,
    ) = read(KoraMessageRead(workspaceId, conversationId, owner, owns, loaded), KoraHistoryDirection.NEWER)

    private suspend fun read(
        request: KoraMessageRead,
        direction: KoraHistoryDirection,
    ) = readGate.withLock {
        if (!request.owns()) return@withLock
        window.cooldown()?.let {
            fail(request.conversationId, it)
            return@withLock
        }
        val result = readOnce(request, direction)
        if (!request.owns() || result is Outcome.Success) return@withLock
        val error = (result as Outcome.Failure).error
        if (shouldRebaseKoraHistory(error, window.viewport)) {
            val retry = readOnce(request, KoraHistoryDirection.REFRESH)
            if (request.owns() && retry is Outcome.Failure) fail(request.conversationId, retry.error)
        } else {
            fail(request.conversationId, error)
        }
    }

    private suspend fun readOnce(
        request: KoraMessageRead,
        direction: KoraHistoryDirection,
    ): Outcome<Unit> {
        val seek = window.seek(direction)
        val result = readPage(request, direction, seek)
        if (!request.owns()) return Outcome.Success(Unit)
        return when (result) {
            is Outcome.Failure -> result
            is Outcome.Success -> accept(result.value, direction, seek, request.loaded)
        }
    }

    private suspend fun readPage(
        request: KoraMessageRead,
        direction: KoraHistoryDirection,
        seek: KoraHistorySeek,
    ): Outcome<AiHistoryPage> {
        if (direction == KoraHistoryDirection.NEWEST && current().pendingOutgoing?.conversationId == request.conversationId) {
            val recovery = recoverPending(request)
            if (recovery is Outcome.Failure) return recovery
        }
        if (!request.owns()) return Outcome.Failure(AppError.Authentication("The history owner changed."))
        val query = AiMessagePageQuery(anchorMessageId = seek.anchorId, beforeMessageId = seek.beforeId)
        return repository.messageWindow(request.workspaceId, request.conversationId, query, request.owner)
    }

    private suspend fun recoverPending(request: KoraMessageRead): Outcome<Unit> {
        val pending = current().pendingOutgoing ?: return Outcome.Success(Unit)
        val response = repository.recoverExchange(request.workspaceId, request.conversationId, pending.clientMessageId)
        if (!request.owns()) return Outcome.Success(Unit)
        return when (response) {
            is Outcome.Failure -> response
            is Outcome.Success -> acceptRecovered(pending.clientMessageId, response.value)
        }
    }

    private fun acceptRecovered(
        clientMessageId: String,
        status: AiExchangeRecovery?,
    ): Outcome<Unit> {
        val result = status?.result
        return when {
            status == null -> Outcome.Failure(AppError.Validation("Saved-send recovery requires incremental exchange support."))
            status.state != "completed" || result == null -> Outcome.Failure(status.recoveryError())
            current().pendingOutgoing?.clientMessageId != clientMessageId -> Outcome.Success(Unit)
            else -> {
                window.invalidateMetadata()
                publish(
                    current().copy(
                        acknowledgedMessages = listOf(result.userMessage, result.assistantMessage),
                        messageTotalCount = null,
                        messageCursor = null,
                        messageHasNewer = false,
                    ),
                )
                recovered(result)
                Outcome.Success(Unit)
            }
        }
    }

    private fun accept(
        value: AiHistoryPage,
        direction: KoraHistoryDirection,
        seek: KoraHistorySeek,
        loaded: (AiConversationDetail) -> Unit,
    ): Outcome<Unit> =
        when (val accepted = window.accept(value.page, direction, seek)) {
            is Outcome.Failure -> accepted
            is Outcome.Success -> {
                val snapshot = accepted.value
                loaded(value.conversation.copy(messages = snapshot.rows.asReversed()))
                publish(
                    current().copy(
                        messageCursor = if (snapshot.hasOlder) "older:${snapshot.publication}" else null,
                        messageHasNewer = snapshot.hasNewer,
                        messageTotalCount = snapshot.totalCount,
                        messagePublication = snapshot.publication,
                        messageViewport = window.viewport,
                        messageLoading = false,
                        messageRefreshRequired = false,
                        acknowledgedMessages =
                            current().acknowledgedMessages.filterNot { receipt ->
                                snapshot.rows.any { it.id == receipt.id }
                            },
                    ),
                )
                Outcome.Success(Unit)
            }
        }

    private fun fail(
        conversationId: Long,
        error: AppError,
    ) {
        val denied = window.recordFailure(error)
        val state = if (denied) current().withoutMessageAuthority() else current()
        publish(state.copy(messageLoading = false, messageRefreshRequired = true, error = error))
        failed(conversationId, error)
    }
}

internal data class KoraMessageRead(
    val workspaceId: Int,
    val conversationId: Long,
    val owner: CollectionOwner?,
    val owns: () -> Boolean,
    val loaded: (AiConversationDetail) -> Unit,
)

private fun KoraUiState.withoutMessageAuthority(): KoraUiState =
    copy(
        current = null,
        acknowledgedMessages = emptyList(),
        messageCursor = null,
        messageHasNewer = false,
        messageTotalCount = null,
        pendingActions = emptyList(),
        pendingActionCount = null,
        pendingActionCursor = null,
        contextAvailable = false,
    )

private fun KoraHistoryWindow<AiConversationMessage>.refreshDirection(): KoraHistoryDirection =
    if (snapshot.rows.isEmpty()) KoraHistoryDirection.NEWEST else KoraHistoryDirection.REFRESH
