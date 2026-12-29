package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.model.AiConversationPageQuery
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class KoraLibraryPaging(
    private val repository: AiRepository,
    private val current: () -> KoraLibraryUiState,
    private val publish: (KoraLibraryUiState) -> Unit,
) {
    private val window = KoraHistoryWindow(AiConversationSummary::id)
    private val readGate = Mutex()

    fun reset() = window.reset()

    fun observe(viewport: KoraHistoryViewport) = window.observe(viewport)

    fun acknowledgeDeleted(id: Long) {
        window.acknowledgeDeleted(id)
        publishSnapshot()
    }

    suspend fun load(
        workspaceId: Int,
        cursor: String?,
        owns: () -> Boolean,
    ) = load(workspaceId, cursor, null, owns)

    suspend fun load(
        workspaceId: Int,
        cursor: String?,
        owner: CollectionOwner?,
        owns: () -> Boolean,
    ) {
        val direction = if (cursor != null) KoraHistoryDirection.OLDER else refreshDirection()
        read(workspaceId, direction, owns, owner)
    }

    suspend fun newer(
        workspaceId: Int,
        owns: () -> Boolean,
        owner: CollectionOwner?,
    ) = read(workspaceId, KoraHistoryDirection.NEWER, owns, owner)

    private suspend fun read(
        workspaceId: Int,
        direction: KoraHistoryDirection,
        owns: () -> Boolean,
        owner: CollectionOwner?,
    ) = readGate.withLock {
        if (!owns()) return@withLock
        window.cooldown()?.let {
            fail(it)
            return@withLock
        }
        val result = readOnce(workspaceId, direction, owns, owner)
        if (!owns() || result is Outcome.Success) return@withLock
        val error = (result as Outcome.Failure).error
        if (shouldRebaseKoraHistory(error, window.viewport)) {
            val retry = readOnce(workspaceId, KoraHistoryDirection.REFRESH, owns, owner)
            if (owns() && retry is Outcome.Failure) fail(retry.error)
        } else {
            fail(error)
        }
    }

    private suspend fun readOnce(
        workspaceId: Int,
        direction: KoraHistoryDirection,
        owns: () -> Boolean,
        owner: CollectionOwner?,
    ): Outcome<Unit> {
        if (!owns()) return Outcome.Success(Unit)
        val seek = window.seek(direction)
        val query = AiConversationPageQuery(anchorConversationId = seek.anchorId, beforeConversationId = seek.beforeId)
        val result = repository.conversationWindow(workspaceId, query, owner)
        if (!owns()) return Outcome.Success(Unit)
        return when (result) {
            is Outcome.Failure -> result
            is Outcome.Success ->
                when (val accepted = window.accept(result.value, direction, seek)) {
                    is Outcome.Failure -> accepted
                    is Outcome.Success -> {
                        publishSnapshot()
                        Outcome.Success(Unit)
                    }
                }
        }
    }

    private fun publishSnapshot() {
        val snapshot = window.snapshot
        publish(
            current().copy(
                conversations = snapshot.rows,
                loading = false,
                refreshing = false,
                nextCursor = if (snapshot.hasOlder) "older:${snapshot.publication}" else null,
                hasNewer = snapshot.hasNewer,
                totalCount = snapshot.totalCount,
                collectionVersion = snapshot.revision,
                publication = snapshot.publication,
                viewport = window.viewport,
                error = null,
                refreshRequired = snapshot.revision == null,
                continuationPaused = false,
            ),
        )
    }

    private fun refreshDirection() = if (window.snapshot.rows.isEmpty()) KoraHistoryDirection.NEWEST else KoraHistoryDirection.REFRESH

    private fun fail(error: AppError) {
        val denied = window.recordFailure(error)
        val state = current()
        publish(
            state.copy(
                conversations = if (denied) emptyList() else state.conversations,
                nextCursor = if (denied) null else state.nextCursor,
                hasNewer = if (denied) false else state.hasNewer,
                totalCount = if (denied) null else state.totalCount,
                collectionVersion = if (denied) null else state.collectionVersion,
                loading = false,
                refreshing = false,
                refreshRequired = true,
                error = error,
                continuationPaused = true,
            ),
        )
    }
}
