package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import kotlinx.coroutines.flow.first

internal data class BoardChoiceReadResult(
    val page: BoardCatalogPage,
    val hasEarlier: Boolean? = null,
)

/** At most a page and one reverse-availability proof, each under the same current owner. */
internal class BoardChoicePageReader(
    private val repository: BoardCatalogRepository,
    private val state: () -> BoardChoiceState,
    private val owner: () -> CollectionOwner?,
    private val readId: () -> Long,
    private val claimScopeProof: () -> Boolean,
) {
    suspend fun read(request: BoardChoiceRead): Outcome<BoardChoiceReadResult>? {
        if (!owns(request)) return null
        val result =
            repository.page(
                request.workspace,
                request.query,
                request.seek.cursor,
                false,
                request.seek.anchor,
                request.owner,
                beforeBoardId = request.seek.before,
            )
        if (!owns(request)) return null
        return when (result) {
            is Outcome.Failure -> {
                if (request.needsBoardChoiceScopeProof(result.error)) {
                    proveScope(request)
                } else {
                    result
                }
            }
            is Outcome.Success -> {
                if (request.direction == BoardChoiceDirection.REFRESH && request.seek.anchor != null) {
                    proveEarlier(request, result.value)
                } else {
                    Outcome.Success(BoardChoiceReadResult(result.value))
                }
            }
        }
    }

    private suspend fun proveEarlier(
        request: BoardChoiceRead,
        page: BoardCatalogPage,
    ): Outcome<BoardChoiceReadResult>? {
        val proof =
            repository.page(
                request.workspace,
                request.query,
                null,
                false,
                expectedOwner = request.owner,
                beforeBoardId = request.seek.anchor,
            )
        if (!owns(request)) return null
        if (proof is Outcome.Failure) return if (proof.error is AppError.NotFound) proveScope(request) else proof
        val value = (proof as Outcome.Success).value
        val proofRequest = request.copy(direction = BoardChoiceDirection.EARLIER, seek = BoardChoiceSeek(before = request.seek.anchor))
        val proofState = BoardChoiceState(collectionVersion = page.page.collectionVersion)
        val changedCount =
            value.page.totalCount != page.page.totalCount ||
                value.activeCount != page.activeCount ||
                value.archivedCount != page.archivedCount
        val invalid =
            validateBoardChoicePage(proofState, value, proofRequest)
                ?: AppError.Validation("Board totals changed during the anchor read.").takeIf { changedCount }
        return if (invalid !=
            null
        ) {
            Outcome.Failure(invalid)
        } else {
            Outcome.Success(BoardChoiceReadResult(page, value.page.items.isNotEmpty()))
        }
    }

    private suspend fun owns(request: BoardChoiceRead): Boolean {
        val transportOwner = repository.collectionOwner.first()
        val current = state()
        val sameScope =
            current.readerGeneration == request.generation && current.workspaceId == request.workspace && current.query == request.query
        return request.owner == transportOwner && request.owner == owner() && request.readId == readId() && sameScope
    }

    private suspend fun proveScope(request: BoardChoiceRead): Outcome<BoardChoiceReadResult>? {
        if (!claimScopeProof()) return missingBoardProof("paging_anchor_unconfirmed")
        val proof = repository.page(request.workspace, request.query, null, false, expectedOwner = request.owner)
        if (!owns(request)) return null
        if (proof is Outcome.Failure) {
            val denied =
                proof.error is AppError.Authentication ||
                    proof.error is AppError.Access ||
                    proof.error is AppError.FeatureDenied ||
                    proof.error is AppError.NotFound
            return if (denied) proof else missingBoardProof("paging_anchor_unconfirmed")
        }
        val value = (proof as Outcome.Success).value
        val first = request.copy(direction = BoardChoiceDirection.FIRST, seek = BoardChoiceSeek())
        val invalid = validateBoardChoicePage(BoardChoiceState(), value, first)
        return missingBoardProof(if (invalid == null) "paging_anchor_missing" else "paging_anchor_unconfirmed")
    }

    suspend fun detail(
        boardId: Int,
        generation: Long,
        publication: Long,
    ): Outcome<Board>? {
        val captured = state()
        val workspace = captured.workspaceId ?: return null
        val capturedOwner = owner() ?: return null
        if (!captured.matches(generation, publication) || !ownsSelection(captured, capturedOwner, boardId)) return null
        val result = repository.metadata(workspace, boardId, expectedOwner = capturedOwner)
        return if (ownsSelection(captured, capturedOwner, boardId)) validateBoardChoiceDetail(result, workspace, boardId) else null
    }

    private suspend fun ownsSelection(
        captured: BoardChoiceState,
        expectedOwner: CollectionOwner,
        boardId: Int,
    ): Boolean {
        val transportOwner = repository.collectionOwner.first()
        val current = state()
        val sameWindow = current.matches(captured.readerGeneration, captured.publication) && current.workspaceId == captured.workspaceId
        return transportOwner == expectedOwner && owner() == expectedOwner && sameWindow && current.items.any { it.id == boardId }
    }
}

private fun missingBoardProof(code: String) =
    Outcome.Failure(
        AppError.Conflict("The visible board boundary is unavailable. Refresh the choices.", code),
    )
