package com.johnsontech.kanbantasker.feature.boards

internal class BoardTaskRecoveryGuard(
    val owns: suspend () -> Boolean,
    val protectedIds: () -> List<Int>,
)

internal fun BoardTaskWindowState.recoveryAnchor(
    fromHead: Boolean,
    fallback: Int?,
): Int? = if (!fromHead && hasEarlier) items.firstOrNull()?.id ?: fallback else null

internal fun BoardTaskWindowState.protectedIds(
    viewport: BoardTaskViewport?,
    pins: Set<Int>,
): List<Int> = items.filter { it.id == viewport?.taskId || it.id in pins }.map { it.id }

internal fun RecoveredBoardTaskWindow.needsProtection(ids: List<Int>): Boolean {
    // An exhaustive head proves a missing task was removed; a bounded prefix cannot.
    val exhaustive = nextCursor == null && !firstPage.isAnchoredWindow
    return !exhaustive && !rows.map { it.id }.containsAll(ids)
}
