package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.database.CacheScope
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardSnapshot
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import javax.inject.Inject

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class BoardDataContext
    @Inject
    constructor(
        private val accessRepository: AccessRepository,
        private val sessionRepository: SessionRepository,
        private val cache: DocumentCache,
        val api: KanbanApiService,
        val support: RepositorySupport,
    ) {
        fun boards(workspaceId: Int): Flow<List<Board>> =
            combine(sessionRepository.state, accessRepository.state, ::Pair).flatMapLatest { (session, access) ->
                val user = (session as? SessionState.Authenticated)?.user
                val scope = user?.let { support.scopeFor(it.id, workspaceId) }
                if (access !is AccessState.Granted || scope == null) {
                    flowOf(emptyList())
                } else {
                    cache.observe(scope, CachedDocumentType.BOARD, Board.serializer())
                }
            }

        fun snapshot(
            workspaceId: Int,
            boardId: Int,
        ): Flow<BoardSnapshot?> =
            combine(sessionRepository.state, accessRepository.state, ::Pair).flatMapLatest { (session, access) ->
                val user = (session as? SessionState.Authenticated)?.user
                val scope = user?.let { support.scopeFor(it.id, workspaceId) }
                if (access !is AccessState.Granted || scope == null) {
                    flowOf(null)
                } else {
                    cache
                        .observe(scope, CachedDocumentType.BOARD_SNAPSHOT, BoardSnapshot.serializer())
                        .map { snapshots -> snapshots.firstOrNull { it.board.id == boardId } }
                }
            }

        suspend fun refreshBoards(
            workspaceId: Int,
            operation: RepositoryOperation,
        ): List<Board> {
            val boards = api.readBoardMetadataCatalog(workspaceId, operation::ensureCurrent)
            operation.ensureCurrent()
            cache.replace(
                operation.scope(workspaceId),
                CachedDocumentType.BOARD,
                boards,
                Board.serializer(),
            ) { it.id.toString() }
            return boards
        }

        suspend fun refreshBoard(
            workspaceId: Int,
            boardId: Int,
            operation: RepositoryOperation,
        ): BoardSnapshot {
            val board =
                refreshBoards(workspaceId, operation).firstOrNull { it.id == boardId }
                    ?: error("Board $boardId was not found.")
            val snapshot =
                BoardSnapshot(
                    board = board,
                    columns = api.readConfiguredColumnCatalog(workspaceId, boardId, operation::ensureCurrent),
                    tasks = api.readTaskMetadataCatalog(workspaceId, boardId, operation::ensureCurrent),
                    tags = readCompleteCollection(operation::ensureCurrent) { cursor -> api.tags(workspaceId, cursor) },
                )
            operation.ensureCurrent()
            val scope = operation.scope(workspaceId)
            cache.replace(
                scope,
                CachedDocumentType.BOARD_SNAPSHOT,
                snapshotRows(scope).filterNot { it.board.id == boardId } + snapshot,
                BoardSnapshot.serializer(),
            ) { it.board.id.toString() }
            return snapshot
        }

        suspend fun findTask(
            workspaceId: Int,
            taskId: Int,
        ): KanbanTask = api.task(workspaceId, taskId)

        private suspend fun snapshotRows(scope: CacheScope): List<BoardSnapshot> =
            cache.observe(scope, CachedDocumentType.BOARD_SNAPSHOT, BoardSnapshot.serializer()).first()
    }
