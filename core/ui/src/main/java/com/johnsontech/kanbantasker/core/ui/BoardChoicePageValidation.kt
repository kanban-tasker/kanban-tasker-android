package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage

internal fun validateBoardChoicePage(
    state: BoardChoiceState,
    result: BoardCatalogPage,
    request: BoardChoiceRead,
): AppError? =
    boardChoiceShapeError(result, request.workspace)
        ?: boardChoiceCountError(state, result, request)
        ?: boardChoiceRevisionError(state, result, request.direction)
        ?: boardChoiceBoundaryError(result, request.seek)
        ?: boardChoiceProgressError(state, result, request)

private fun boardChoiceShapeError(
    result: BoardCatalogPage,
    workspace: Int,
): AppError? {
    val page = result.page
    val ids = page.items.map { it.id }
    val invalidRows = page.items.any { it.id <= 0 || it.workspaceId != workspace || it.archivedAt != null }
    val invalidPage = page.items.size > BOARD_CHOICE_PAGE_SIZE || ids.size != ids.distinct().size || page.collectionVersion.isBlank()
    return if (invalidRows || invalidPage) AppError.Validation("Board discovery returned an invalid page.") else null
}

private fun boardChoiceCountError(
    state: BoardChoiceState,
    result: BoardCatalogPage,
    request: BoardChoiceRead,
): AppError? {
    val total = result.page.totalCount
    if (request.seek.cursor == null && (total == null || total < result.page.items.size)) {
        return AppError.Validation("Complete board totals are unavailable.")
    }
    val projected =
        if (request.direction.isBoardChoiceContinuation()) {
            (state.items.map { it.id } + result.page.items.map { it.id }).distinct().size.coerceAtMost(BOARD_CHOICE_LIMIT)
        } else {
            result.page.items.size
        }
    return if (total != null && total < projected) AppError.Validation("Board totals contradict the retained interval.") else null
}

private fun boardChoiceRevisionError(
    state: BoardChoiceState,
    result: BoardCatalogPage,
    direction: BoardChoiceDirection,
): AppError? =
    if (direction.isBoardChoiceContinuation() && state.collectionVersion != result.page.collectionVersion) {
        AppError.Conflict("Boards changed. Refresh the choices.", "paging_collection_changed")
    } else {
        null
    }

private fun boardChoiceBoundaryError(
    result: BoardCatalogPage,
    seek: BoardChoiceSeek,
): AppError? {
    if (result.isAnchoredWindow != (seek.anchor != null || seek.before != null)) {
        return AppError.Validation("The board seek was not preserved.")
    }
    val missingAnchor =
        seek.cursor == null &&
            seek.anchor != null &&
            result.page.items
                .firstOrNull()
                ?.id != seek.anchor
    return when {
        missingAnchor -> AppError.Validation("The visible board anchor was not returned.")
        seek.before != null && result.page.items.any { it.id == seek.before } ->
            AppError.Validation(
                "The exclusive board boundary was returned.",
            )
        else -> null
    }
}

private fun boardChoiceProgressError(
    state: BoardChoiceState,
    result: BoardCatalogPage,
    request: BoardChoiceRead,
): AppError? {
    val allowed = request.seek.anchor.takeIf { request.seek.cursor == null }
    val overlaps = result.page.items.filter { row -> state.items.any { it.id == row.id } }
    return when {
        request.direction.isBoardChoiceContinuation() && overlaps.any { it.id != allowed } ->
            AppError.Validation("Board continuation repeated a retained identity.")
        result.page.nextCursor != null && result.page.items.none { it.id != allowed } ->
            AppError.Validation("Board continuation did not advance.")
        else -> null
    }
}

private fun BoardChoiceDirection.isBoardChoiceContinuation() = this == BoardChoiceDirection.LATER || this == BoardChoiceDirection.EARLIER
