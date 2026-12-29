package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner

internal enum class BoardChoiceDirection { FIRST, LATER, EARLIER, REFRESH }

internal data class BoardChoiceSeek(
    val cursor: String? = null,
    val anchor: Int? = null,
    val before: Int? = null,
)

internal data class BoardChoiceRead(
    val workspace: Int,
    val owner: CollectionOwner,
    val generation: Long,
    val readId: Long,
    val query: String,
    val direction: BoardChoiceDirection,
    val seek: BoardChoiceSeek,
)

internal fun BoardChoiceState.canRead() = !loading && !refreshRequired && error == null

internal fun BoardChoiceState.matches(
    generation: Long,
    published: Long,
) = readerGeneration == generation && publication == published

internal fun BoardChoiceState.owns(viewport: BoardChoiceViewport) = matches(viewport.readerGeneration, viewport.publication)

internal fun boardChoiceSeek(
    state: BoardChoiceState,
    direction: BoardChoiceDirection,
    cursor: String?,
    anchor: Int?,
): BoardChoiceSeek =
    when (direction) {
        BoardChoiceDirection.FIRST -> BoardChoiceSeek()
        BoardChoiceDirection.REFRESH -> BoardChoiceSeek(anchor = state.viewport?.id)
        BoardChoiceDirection.EARLIER -> BoardChoiceSeek(before = state.items.firstOrNull()?.id)
        BoardChoiceDirection.LATER ->
            if (state.items.size < BOARD_CHOICE_LIMIT && cursor != null) {
                BoardChoiceSeek(cursor, anchor)
            } else {
                BoardChoiceSeek(anchor = state.items.lastOrNull()?.id)
            }
    }

internal fun boardChoicePageError(
    state: BoardChoiceState,
    result: BoardCatalogPage,
    request: BoardChoiceRead,
    recentCursor: String?,
): AppError? {
    val next = result.page.nextCursor
    if (next != null && (next == request.seek.cursor || next == recentCursor)) return AppError.Conflict("Board paging did not advance.")
    return validateBoardChoicePage(state, result, request)
}

internal fun retainBoardChoices(
    state: BoardChoiceState,
    result: BoardCatalogPage,
    request: BoardChoiceRead,
    earlier: Boolean? = null,
): BoardChoiceState? {
    val merged = mergeBoardChoices(state, result, request)
    val rows =
        if (request.direction ==
            BoardChoiceDirection.EARLIER
        ) {
            merged.take(BOARD_CHOICE_LIMIT)
        } else {
            merged.takeLast(BOARD_CHOICE_LIMIT)
        }
    val viewport = state.viewport
    if (viewport != null && rows.none { it.id == viewport.id }) return null
    val publication = state.publication + 1
    return state.copy(
        items = rows,
        totalCount = result.page.totalCount ?: state.totalCount,
        collectionVersion = result.page.collectionVersion,
        activeCount = result.activeCount ?: state.activeCount,
        archivedCount = result.archivedCount ?: state.archivedCount,
        loaded = true,
        loading = false,
        error = null,
        refreshRequired = false,
        publication = publication,
        viewport = viewport?.copy(publication = publication),
        hasEarlier = earlier ?: boardChoiceHasEarlier(state, request.direction, result.page.nextCursor, merged.size > rows.size),
        hasMore = boardChoiceHasMore(state, request.direction, result.page.nextCursor, merged.size > rows.size),
    )
}

private fun mergeBoardChoices(
    state: BoardChoiceState,
    result: BoardCatalogPage,
    request: BoardChoiceRead,
) = when (request.direction) {
    BoardChoiceDirection.LATER -> state.items + result.page.items.filterNot { it.id == request.seek.anchor }
    BoardChoiceDirection.EARLIER -> result.page.items + state.items
    else -> result.page.items
}

private fun boardChoiceHasMore(
    state: BoardChoiceState,
    direction: BoardChoiceDirection,
    next: String?,
    trimmed: Boolean,
) = if (direction == BoardChoiceDirection.EARLIER) state.hasMore || trimmed else next != null

private fun boardChoiceHasEarlier(
    state: BoardChoiceState,
    direction: BoardChoiceDirection,
    next: String?,
    trimmed: Boolean,
): Boolean =
    when (direction) {
        BoardChoiceDirection.FIRST, BoardChoiceDirection.REFRESH -> false
        BoardChoiceDirection.EARLIER -> next != null
        BoardChoiceDirection.LATER -> state.hasEarlier || trimmed
    }

internal fun validateBoardChoiceDetail(
    result: Outcome<Board>,
    workspace: Int,
    boardId: Int,
): Outcome<Board> =
    when (result) {
        is Outcome.Success ->
            if (result.value.id == boardId &&
                result.value.workspaceId == workspace &&
                result.value.archivedAt == null
            ) {
                result
            } else {
                staleBoardChoiceSelection()
            }
        is Outcome.Failure -> result
    }

internal fun staleBoardChoiceSelection() = Outcome.Failure(AppError.Conflict("Board selection changed. Choose the board again."))

internal fun BoardChoiceState.withoutBoardChoiceMetadata() =
    copy(
        collectionVersion = null,
        totalCount = null,
        activeCount = null,
        archivedCount = null,
        hasMore = false,
        hasEarlier = false,
    )

internal fun canRetargetMissingBoard(
    state: BoardChoiceState,
    request: BoardChoiceRead,
): Boolean {
    val visible = state.viewport?.id ?: return false
    return visible != (request.seek.anchor ?: request.seek.before) && state.items.any { it.id == visible }
}

internal const val BOARD_CHOICE_LIMIT = 300
internal const val BOARD_CHOICE_PAGE_SIZE = 50
