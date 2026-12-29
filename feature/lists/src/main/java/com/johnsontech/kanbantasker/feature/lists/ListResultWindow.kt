package com.johnsontech.kanbantasker.feature.lists

import com.johnsontech.kanbantasker.core.common.AppError
import java.util.concurrent.atomic.AtomicLong

internal enum class ListLoadDirection { INITIAL, LATER, EARLIER }

private val listPublications = AtomicLong()

/** Fence delayed viewport events even when a list or expanded-group reader has been recreated. */
internal fun nextListPublication(): Long = listPublications.incrementAndGet()

internal fun canResetListAnchor(
    error: AppError,
    anchor: Int?,
    before: Int?,
): Boolean = error is AppError.NotFound && (anchor != null || before != null)

internal data class ListResultWindow<T>(
    val rows: List<T>,
    val droppedEarlier: Boolean,
    val droppedLater: Boolean,
)

/** Keep a bounded overlap and never discard the row currently anchoring the viewport. */
internal fun <T> retainListWindow(
    current: List<T>,
    incoming: List<T>,
    direction: ListLoadDirection,
    visibleKey: Any?,
    key: (T) -> Any,
): ListResultWindow<T>? {
    val merged = mergeListRows(current, incoming, direction, key)
    val rows = trimListRows(merged, direction)

    if (direction != ListLoadDirection.INITIAL && visibleKey != null && rows.none { key(it) == visibleKey }) return null

    val trimmed = rows.size < merged.size
    return ListResultWindow(
        rows,
        droppedEarlier = trimmed && direction != ListLoadDirection.EARLIER,
        droppedLater = trimmed && direction == ListLoadDirection.EARLIER,
    )
}

private fun <T> mergeListRows(
    current: List<T>,
    incoming: List<T>,
    direction: ListLoadDirection,
    key: (T) -> Any,
): List<T> {
    val renewed = incoming.associateBy(key)
    val ordered =
        when (direction) {
            ListLoadDirection.INITIAL -> incoming
            ListLoadDirection.LATER -> current + incoming
            ListLoadDirection.EARLIER -> incoming + current
        }

    return ordered.distinctBy(key).map { renewed[key(it)] ?: it }
}

internal fun <T> listPageAdvanced(
    current: List<T>,
    incoming: List<T>,
    next: String?,
    direction: ListLoadDirection,
    key: (T) -> Any,
): Boolean {
    if (direction == ListLoadDirection.INITIAL || next == null) return true
    val retainedKeys = current.map(key).toSet()
    return incoming.any { key(it) !in retainedKeys }
}

private fun <T> trimListRows(
    rows: List<T>,
    direction: ListLoadDirection,
): List<T> =
    when (direction) {
        // Complete legacy responses have no seek contract; never strand already loaded rows.
        ListLoadDirection.INITIAL -> rows
        ListLoadDirection.EARLIER -> rows.take(ListPagingLimits.ROWS_PER_WINDOW)
        ListLoadDirection.LATER -> rows.takeLast(ListPagingLimits.ROWS_PER_WINDOW)
    }

internal data class ListWindowNavigation(
    val hasMore: Boolean,
    val hasEarlier: Boolean,
)

internal data class ListWindowPage(
    val next: String?,
    val total: Int?,
    val anchored: Boolean,
)

internal data class ListWindowRestoration(
    val itemId: Int?,
    val generation: Long,
)

internal fun <T> listWindowNavigation(
    previous: ListWindowNavigation,
    retained: ListResultWindow<T>,
    direction: ListLoadDirection,
    page: ListWindowPage,
): ListWindowNavigation =
    when (direction) {
        ListLoadDirection.INITIAL -> ListWindowNavigation(page.next != null, page.anchored && retained.rows.size != page.total)
        ListLoadDirection.LATER -> ListWindowNavigation(page.next != null, previous.hasEarlier || retained.droppedEarlier)
        ListLoadDirection.EARLIER -> ListWindowNavigation(previous.hasMore || retained.droppedLater, page.next != null)
    }

internal fun listVersionContinues(
    version: String,
    previous: String?,
    direction: ListLoadDirection,
    next: String?,
    cursors: ListCursorHistory,
): Boolean {
    if (version.isBlank()) return false
    if (direction != ListLoadDirection.INITIAL && previous != version) return false

    return next?.let { it.isNotBlank() && it !in cursors } != false
}
