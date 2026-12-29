package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BoardTaskPageRepository
import com.johnsontech.kanbantasker.core.model.BoardTaskPageQuery
import com.johnsontech.kanbantasker.core.model.BoardTaskSummary
import com.johnsontech.kanbantasker.core.model.BoardTaskSummaryPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner

/** Recovery commits only one coherent, bounded window; intermediate reads remain private. */
internal class BoardTaskWindowRecovery(
    private val reader: BoardTaskPageRepository,
) {
    suspend fun readPreserving(
        workspaceId: Int,
        selected: BoardTaskPageQuery,
        owner: CollectionOwner,
        retainedCount: Int,
        guard: BoardTaskRecoveryGuard,
    ): Outcome<RecoveredBoardTaskWindow>? {
        val initial = read(workspaceId, selected, owner, retainedCount, guard.owns) ?: return null
        val ids = guard.protectedIds()
        if (initial !is Outcome.Success || !initial.value.needsProtection(ids)) return initial
        // At most one further bounded read, anchored before the live viewport/pins.
        val anchored = read(workspaceId, selected.copy(anchorTaskId = ids.first()), owner, retainedCount, guard.owns) ?: return null
        return validateProtected(anchored, guard.protectedIds(), ids.first())
    }

    private fun validateProtected(
        result: Outcome<RecoveredBoardTaskWindow>,
        protectedIds: List<Int>,
        anchor: Int,
    ): Outcome<RecoveredBoardTaskWindow> {
        if (result !is Outcome.Success) return result
        // A 404 fallback proves only the requested anchor disappeared, not the
        // other protected cards. Never drop those merely because the anchor moved.
        val required = if (result.value.firstPage.isAnchoredWindow) protectedIds else protectedIds.filterNot { it == anchor }
        return if (result.value.needsProtection(required)) {
            Outcome.Failure(AppError.Conflict("Visible or edited cards no longer fit in one window. Refresh after finishing the edit."))
        } else {
            result
        }
    }

    suspend fun read(
        workspaceId: Int,
        selected: BoardTaskPageQuery,
        owner: CollectionOwner,
        retainedCount: Int,
        owns: suspend () -> Boolean,
    ): Outcome<RecoveredBoardTaskWindow>? {
        val buffer = BoardTaskRecoveryBuffer()
        val requestedCount = retainedCount.coerceIn(BoardTaskWindowRetention.PAGE_SIZE, BoardTaskWindowRetention.LIMIT)
        val readLimit = (requestedCount + BoardTaskWindowRetention.PAGE_SIZE - 1) / BoardTaskWindowRetention.PAGE_SIZE
        var reads = 0
        var request = selected
        do {
            val result = readOwnedPage(reader, workspaceId, request.copy(cursor = buffer.nextCursor), owner, owns) ?: return null
            reads++
            when (result) {
                is Outcome.Failure -> return result
                is Outcome.Success -> {
                    if (!result.value.isAnchoredWindow) request = request.copy(anchorTaskId = null)
                    buffer.append(result.value)?.let { return Outcome.Failure(it) }
                }
            }
        } while (buffer.nextCursor != null && buffer.rows.size < requestedCount && reads < readLimit)
        return buffer.finish(requestedCount)
    }

    private suspend fun readOwnedPage(
        reader: BoardTaskPageRepository,
        workspaceId: Int,
        selected: BoardTaskPageQuery,
        owner: CollectionOwner,
        owns: suspend () -> Boolean,
    ): Outcome<BoardTaskSummaryPage>? {
        if (!owns()) return null
        val result = reader.page(workspaceId, selected, owner)
        if (!owns()) return null
        val missingAnchor = result is Outcome.Failure && result.error.isMissingBoardTaskAnchor(selected)
        return if (selected.cursor == null && missingAnchor) {
            reader.page(workspaceId, selected.copy(anchorTaskId = null, beforeTaskId = null), owner).takeIf { owns() }
        } else {
            result
        }
    }
}

internal data class RecoveredBoardTaskWindow(
    val rows: List<BoardTaskSummary>,
    val firstPage: BoardTaskSummaryPage,
    val nextCursor: String?,
)

private class BoardTaskRecoveryBuffer {
    val rows = mutableListOf<BoardTaskSummary>()
    var firstPage: BoardTaskSummaryPage? = null
        private set
    var nextCursor: String? = null
        private set
    private val seen = mutableSetOf<String>()

    fun append(page: BoardTaskSummaryPage): AppError? {
        if (!coherent(page)) return AppError.Conflict("Cards changed while refreshing this window.")
        val next = page.page.nextCursor
        if (next != null && !seen.add(next)) return AppError.Conflict("The card continuation did not progress.")
        if (firstPage == null) firstPage = page
        rows.addAll(page.page.items)
        nextCursor = next
        return null
    }

    fun finish(requestedCount: Int): Outcome<RecoveredBoardTaskWindow> {
        if (nextCursor != null && rows.size < requestedCount) {
            return Outcome.Failure(AppError.Conflict("The card window could not be refreshed within its read budget."))
        }
        return Outcome.Success(RecoveredBoardTaskWindow(rows.toList(), requireNotNull(firstPage), nextCursor))
    }

    private fun coherent(page: BoardTaskSummaryPage): Boolean =
        (firstPage == null || firstPage?.page?.collectionVersion == page.page.collectionVersion) &&
            rows.size + page.page.items.size <= BoardTaskWindowRetention.LIMIT &&
            page.page.items.none { candidate -> rows.any { it.id == candidate.id } }
}
