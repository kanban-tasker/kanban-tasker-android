package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardColumnPageRepository
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummaryPage

/** One coherent staged replacement, capped to two 50-row reads; never publishes half a recovery. */
internal class BoardHeaderWindowRecovery(
    private val reader: BoardColumnPageRepository,
) {
    suspend fun read(
        selection: BoardHeaderSelection,
        query: BoardColumnPageQuery,
        size: Int,
        owns: suspend () -> Boolean,
    ): Outcome<BoardColumnSummaryPage>? {
        var request = query.copy(cursor = null, beforeColumnId = null)
        var assembled: BoardColumnSummaryPage? = null
        repeat(2) {
            val read = load(selection, request, owns) ?: return null
            val merged = assemble(assembled, read, request)
            if (merged is Outcome.Failure) return merged
            assembled = (merged as Outcome.Success).value
            if (assembled.page.items.size >= size || assembled.page.nextCursor == null) return merged
            request = request.copy(cursor = assembled.page.nextCursor)
        }
        return Outcome.Failure(AppError.Conflict("Column recovery exceeded its bounded read budget."))
    }

    private suspend fun load(
        selection: BoardHeaderSelection,
        query: BoardColumnPageQuery,
        owns: suspend () -> Boolean,
    ): Outcome<BoardColumnSummaryPage>? {
        if (!owns()) return null
        val result = reader.page(selection.workspaceId, selection.boardId, query, selection.owner)
        return if (owns()) result else null
    }

    private fun assemble(
        previous: BoardColumnSummaryPage?,
        result: Outcome<BoardColumnSummaryPage>,
        request: BoardColumnPageQuery,
    ): Outcome<BoardColumnSummaryPage> {
        if (result is Outcome.Failure) return result
        val page = (result as Outcome.Success).value
        if (previous != null && previous.page.collectionVersion != page.page.collectionVersion) return changed()
        val rows = previous?.page?.items.orEmpty() + page.page.items
        if (!valid(rows.size, page.page.nextCursor, request.cursor) || !BoardHeaderWindowPlan.ordered(rows)) return changed()
        val merged =
            if (previous ==
                null
            ) {
                page
            } else {
                previous.copy(page = previous.page.copy(items = rows, nextCursor = page.page.nextCursor))
            }
        return Outcome.Success(merged)
    }

    private fun valid(
        size: Int,
        nextCursor: String?,
        cursor: String?,
    ): Boolean = size <= BoardHeaderWindowPlan.LIMIT && (nextCursor == null || nextCursor != cursor)

    private fun changed() = Outcome.Failure(AppError.Conflict("Columns changed while reading their window."))
}
