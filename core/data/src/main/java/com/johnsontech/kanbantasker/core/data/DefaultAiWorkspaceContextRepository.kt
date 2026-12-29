package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.common.map
import com.johnsontech.kanbantasker.core.domain.AiWorkspaceContextRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DefaultAiWorkspaceContextRepository
    @Inject
    constructor(
        private val boards: BoardRepository,
        private val api: KanbanApiService,
        private val support: RepositorySupport,
    ) : AiWorkspaceContextRepository {
        override suspend fun boardOptions(workspaceId: Int): Outcome<List<Board>> =
            when (val result = boards.refresh(workspaceId)) {
                is Outcome.Success -> Outcome.Success(result.value.filter { it.archivedAt == null })
                is Outcome.Failure -> result
            }

        override suspend fun load(
            workspaceId: Int,
            boardId: Int?,
        ): Outcome<AiWorkspaceContext> = support.call { AiWorkspaceContextReader(api).read(workspaceId, boardId) }

        override suspend fun refreshAfterMutation(
            workspaceId: Int,
            boardId: Int?,
        ): Outcome<Unit> = load(workspaceId, boardId).map { Unit }
    }
