package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage

internal data class BoardTaskWindowPagePlan(
    val rows: List<BoardTaskSummary>,
    val clippedTail: Boolean,
    val earlier: Boolean,
    val more: Boolean,
) {
    companion object {
        fun create(
            current: BoardTaskWindowState,
            result: BoardTaskSummaryPage,
            read: BoardTaskWindowRead,
            viewport: BoardTaskViewport?,
            pins: Set<Int>,
        ): Outcome<BoardTaskWindowPagePlan?> {
            val incoming = incomingRows(current, result, read)
            val combined = if (read.preceding) incoming + current.items else current.items + incoming
            if (combined.map { it.id }.toSet().size != combined.size) {
                return Outcome.Failure(AppError.Conflict("The card window contained duplicate identities."))
            }
            val retained = BoardTaskWindowRetention.retain(combined, viewport, pins, read.preceding) ?: return Outcome.Success(null)
            if (read.preceding && retained.firstOrNull()?.id != combined.firstOrNull()?.id) return Outcome.Success(null)
            return Outcome.Success(plan(current, result, read, combined, retained))
        }

        private fun incomingRows(
            current: BoardTaskWindowState,
            result: BoardTaskSummaryPage,
            read: BoardTaskWindowRead,
        ): List<BoardTaskSummary> {
            val anchor = read.query.anchorTaskId
            val inclusive = !read.preceding && read.query.cursor == null && anchor != null && anchor == current.items.lastOrNull()?.id
            return if (inclusive) result.page.items.drop(1) else result.page.items
        }

        private fun plan(
            current: BoardTaskWindowState,
            result: BoardTaskSummaryPage,
            read: BoardTaskWindowRead,
            combined: List<BoardTaskSummary>,
            retained: List<BoardTaskSummary>,
        ): BoardTaskWindowPagePlan {
            val clippedHead = retained.firstOrNull()?.id != combined.firstOrNull()?.id
            val clippedTail = retained.lastOrNull()?.id != combined.lastOrNull()?.id
            val earlier =
                if (read.preceding) {
                    result.page.nextCursor != null
                } else {
                    current.hasEarlier ||
                        clippedHead ||
                        read.query.anchorTaskId != null
                }
            val more = if (read.preceding) current.hasMore || clippedTail else result.page.nextCursor != null || clippedTail
            return BoardTaskWindowPagePlan(retained, clippedTail, earlier, more)
        }
    }
}

internal data class BoardTaskWindowRead(
    val query: BoardTaskPageQuery,
    val preceding: Boolean,
)

internal fun BoardTaskWindowState.canRead(nowMillis: Long): Boolean = !loading && nowMillis >= retryNotBeforeMillis

internal fun BoardTaskWindowState.publish(
    rows: List<BoardTaskSummary>,
    result: BoardTaskSummaryPage,
    earlier: Boolean,
    more: Boolean,
    viewport: BoardTaskViewport?,
): BoardTaskWindowState {
    val bookmark = viewport?.takeIf { mark -> rows.any { it.id == mark.taskId } }
    return copy(
        items = rows.toList(),
        totalCount = result.page.totalCount ?: totalCount,
        collectionVersion = result.page.collectionVersion,
        loading = false,
        loaded = true,
        readVersion = readVersion + 1,
        hasEarlier = earlier,
        hasMore = more,
        error = null,
        restore = bookmark ?: restore?.takeIf { mark -> rows.any { it.id == mark.taskId } },
        restoreVersion = restoreVersion + if (bookmark != null) 1 else 0,
    )
}
