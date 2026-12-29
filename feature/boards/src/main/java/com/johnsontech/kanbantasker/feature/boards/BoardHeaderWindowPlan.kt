package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BoardColumnPageQuery
import com.johnsontech.kanbantasker.core.model.BoardColumnSummary
import com.johnsontech.kanbantasker.core.model.BoardColumnSummaryPage

internal object BoardHeaderWindowPlan {
    const val LIMIT = 100

    fun create(
        current: BoardHeaderWindowState,
        result: BoardColumnSummaryPage,
        query: BoardColumnPageQuery,
        protection: BoardHeaderProtection,
    ): Outcome<BoardHeaderWindowState?> {
        val preceding = query.beforeColumnId != null
        val incoming = incoming(current, result, query)
        val combined = if (preceding) incoming + current.items else current.items + incoming
        if (!ordered(combined)) return Outcome.Failure(AppError.Conflict("Column identities or ordering changed."))
        val rows = retain(combined, protection, preceding) ?: return Outcome.Success(null)
        if (!accepts(rows, current.items, combined, preceding)) return Outcome.Success(null)
        val edges = edges(current, result, query, combined, rows)
        return Outcome.Success(publish(current, result, rows, edges))
    }

    private fun accepts(
        rows: List<BoardColumnSummary>,
        previous: List<BoardColumnSummary>,
        combined: List<BoardColumnSummary>,
        preceding: Boolean,
    ): Boolean {
        // A pinned window that accepts no new identity must keep its issued cursor.
        val noProgress = rows == previous && combined.size > previous.size
        val refusedHead = preceding && rows.firstOrNull() != combined.firstOrNull()
        return !noProgress && !refusedHead
    }

    private fun incoming(
        current: BoardHeaderWindowState,
        result: BoardColumnSummaryPage,
        query: BoardColumnPageQuery,
    ): List<BoardColumnSummary> {
        val tail =
            current.items
                .lastOrNull()
                ?.column
                ?.id
        val inclusive = query.cursor == null && query.anchorColumnId != null && query.anchorColumnId == tail
        return if (inclusive) result.page.items.drop(1) else result.page.items
    }

    private fun edges(
        current: BoardHeaderWindowState,
        result: BoardColumnSummaryPage,
        query: BoardColumnPageQuery,
        combined: List<BoardColumnSummary>,
        rows: List<BoardColumnSummary>,
    ): BoardHeaderEdges {
        val head = rows.firstOrNull()?.column?.id != combined.firstOrNull()?.column?.id
        val tail = rows.lastOrNull()?.column?.id != combined.lastOrNull()?.column?.id
        return if (query.beforeColumnId != null) {
            BoardHeaderEdges(result.page.nextCursor != null, current.hasMore || tail)
        } else {
            BoardHeaderEdges(current.hasEarlier || head || query.anchorColumnId != null, result.page.nextCursor != null || tail)
        }
    }

    private fun publish(
        current: BoardHeaderWindowState,
        result: BoardColumnSummaryPage,
        rows: List<BoardColumnSummary>,
        edges: BoardHeaderEdges,
    ) = current.copy(
        items = rows,
        totalCount = result.page.totalCount?.toLong() ?: current.totalCount,
        matchedTaskCount = result.matchedTaskCount ?: current.matchedTaskCount,
        collectionVersion = result.page.collectionVersion,
        loaded = true,
        loading = false,
        hasEarlier = edges.earlier,
        hasMore = edges.more,
        error = null,
    )

    fun ordered(rows: List<BoardColumnSummary>): Boolean =
        rows.map { it.column.id }.toSet().size == rows.size &&
            rows.zipWithNext().all { (left, right) ->
                left.column.position < right.column.position ||
                    left.column.position == right.column.position &&
                    left.column.id < right.column.id
            }

    private fun retain(
        rows: List<BoardColumnSummary>,
        protection: BoardHeaderProtection,
        preceding: Boolean,
    ): List<BoardColumnSummary>? {
        if (rows.size <= LIMIT) return rows.toList()
        val visible = rows.indexOfFirst { it.column.id == protection.viewport?.columnId }
        val protected = rows.indices.filter { rows[it].column.id in protection.pins }.toMutableList()
        if (visible >= 0) {
            protected.add((visible - 8).coerceAtLeast(0))
            protected.add((visible + 8).coerceAtMost(rows.lastIndex))
        } else {
            protected.add(0)
        }
        val first = protected.min()
        val last = protected.max()
        if (last - first >= LIMIT) return null
        val earliest = (last - LIMIT + 1).coerceAtLeast(0)
        val latest = minOf(first, rows.size - LIMIT)
        val preferred = if (preceding) 0 else rows.size - LIMIT
        val start = preferred.coerceIn(earliest, latest)
        return rows.subList(start, start + LIMIT).toList()
    }
}

internal data class BoardHeaderProtection(
    val viewport: BoardHeaderViewport? = null,
    val pins: Set<Int> = emptySet(),
)

internal data class BoardHeaderEdges(
    val earlier: Boolean,
    val more: Boolean,
)
