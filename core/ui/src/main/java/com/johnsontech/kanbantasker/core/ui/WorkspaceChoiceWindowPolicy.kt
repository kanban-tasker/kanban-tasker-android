package com.johnsontech.kanbantasker.core.ui

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage

internal enum class WorkspaceChoiceDirection { FIRST, LATER, EARLIER, REFRESH }

internal data class WorkspaceChoiceSeek(
    val cursor: String? = null,
    val anchor: Int? = null,
    val before: Int? = null,
)

internal fun workspaceChoiceSeek(
    state: WorkspaceChoiceState,
    direction: WorkspaceChoiceDirection,
    cursorAnchor: Int?,
): WorkspaceChoiceSeek =
    when (direction) {
        WorkspaceChoiceDirection.FIRST -> WorkspaceChoiceSeek()
        WorkspaceChoiceDirection.REFRESH -> WorkspaceChoiceSeek(anchor = state.viewport?.workspaceId)
        WorkspaceChoiceDirection.EARLIER -> WorkspaceChoiceSeek(before = state.items.firstOrNull()?.id)
        WorkspaceChoiceDirection.LATER ->
            if (state.items.size < WORKSPACE_CHOICE_LIMIT && state.nextCursor != null) {
                WorkspaceChoiceSeek(state.nextCursor, cursorAnchor)
            } else {
                WorkspaceChoiceSeek(anchor = state.items.lastOrNull()?.id)
            }
    }

internal fun workspaceChoicePageError(
    state: WorkspaceChoiceState,
    result: WorkspaceCatalogPage,
    direction: WorkspaceChoiceDirection,
    seek: WorkspaceChoiceSeek,
    recentCursor: String?,
): AppError? {
    val page = result.page
    if (!validWorkspaceRows(result) || !validWorkspaceSeek(result, seek)) return changedWorkspaceWindow()
    if (direction.isContinuation() && page.collectionVersion != state.collectionVersion) return changedWorkspaceWindow()
    if (page.nextCursor != null && (page.nextCursor == seek.cursor || page.nextCursor == recentCursor)) return changedWorkspaceWindow()
    return validateWorkspaceChoiceCounts(result, seek)
}

private fun validWorkspaceSeek(
    result: WorkspaceCatalogPage,
    seek: WorkspaceChoiceSeek,
): Boolean {
    if (result.isAnchoredWindow != (seek.anchor != null || seek.before != null)) return false
    if (seek.anchor != null &&
        seek.cursor == null &&
        result.page.items
            .firstOrNull()
            ?.id != seek.anchor
    ) {
        return false
    }
    return seek.before == null || result.page.items.none { it.id == seek.before }
}

private fun validWorkspaceRows(result: WorkspaceCatalogPage): Boolean {
    val page = result.page
    return page.collectionVersion.isNotBlank() &&
        page.items.size <= WORKSPACE_CHOICE_PAGE_SIZE &&
        page.items.all { it.id > 0 } &&
        page.items.distinctBy(Workspace::id).size == page.items.size &&
        page.nextCursor?.isBlank() != true
}

private fun validateWorkspaceChoiceCounts(
    result: WorkspaceCatalogPage,
    seek: WorkspaceChoiceSeek,
): AppError? {
    if (seek.cursor != null) return null
    val total = result.page.totalCount
    val active = result.activeCount
    val archived = result.archivedCount
    val valid = total != null && total >= result.page.items.size && active != null && active >= 0 && archived != null && archived >= 0
    return if (valid && truthfulWorkspaceFirstPage(result, seek)) null else changedWorkspaceWindow()
}

private fun truthfulWorkspaceFirstPage(
    result: WorkspaceCatalogPage,
    seek: WorkspaceChoiceSeek,
): Boolean {
    if (seek.anchor != null || seek.before != null) return true
    val page = result.page
    return if (page.totalCount == 0) {
        page.items.isEmpty() && page.nextCursor == null
    } else {
        page.items.isNotEmpty() && (page.nextCursor != null || page.items.size == page.totalCount)
    }
}

internal fun retainWorkspaceChoices(
    state: WorkspaceChoiceState,
    result: WorkspaceCatalogPage,
    direction: WorkspaceChoiceDirection,
    seek: WorkspaceChoiceSeek,
    hasEarlier: Boolean,
): WorkspaceChoiceState? {
    val merged = mergeWorkspaceChoices(state, result, direction, seek).distinctBy(Workspace::id)
    val rows =
        if (direction ==
            WorkspaceChoiceDirection.EARLIER
        ) {
            merged.take(WORKSPACE_CHOICE_LIMIT)
        } else {
            merged.takeLast(WORKSPACE_CHOICE_LIMIT)
        }
    val visible = state.viewport
    if (visible != null && direction != WorkspaceChoiceDirection.FIRST && rows.none { it.id == visible.workspaceId }) return null
    val publication = state.publication + 1
    val trimmed = merged.size > rows.size
    val earlier = if (direction == WorkspaceChoiceDirection.LATER) state.hasEarlier || trimmed else hasEarlier
    val more = if (direction == WorkspaceChoiceDirection.EARLIER) state.hasMore || trimmed else result.page.nextCursor != null
    return publishWorkspaceChoices(state.copy(items = rows, hasMore = more, hasEarlier = earlier), result, direction, publication)
}

private fun publishWorkspaceChoices(
    state: WorkspaceChoiceState,
    result: WorkspaceCatalogPage,
    direction: WorkspaceChoiceDirection,
    publication: Long,
): WorkspaceChoiceState {
    val visible = state.viewport
    val fresh = !direction.isContinuation()
    return state.copy(
        loading = false,
        totalCount = result.page.totalCount ?: state.totalCount,
        collectionVersion = result.page.collectionVersion,
        activeCount = result.activeCount ?: state.activeCount,
        archivedCount = result.archivedCount ?: state.archivedCount,
        nextCursor = if (direction == WorkspaceChoiceDirection.EARLIER) null else result.page.nextCursor,
        publication = publication,
        viewport = visible?.copy(publication = publication),
        restoreViewport = if (fresh) visible?.copy(publication = publication) else state.restoreViewport,
        restoreGeneration = if (fresh) state.restoreGeneration + 1 else state.restoreGeneration,
        error = null,
        refreshRequired = false,
        isAnchoredWindow = result.isAnchoredWindow || state.hasEarlier,
        anchorMissing = false,
    )
}

private fun mergeWorkspaceChoices(
    state: WorkspaceChoiceState,
    result: WorkspaceCatalogPage,
    direction: WorkspaceChoiceDirection,
    seek: WorkspaceChoiceSeek,
): List<Workspace> =
    when (direction) {
        WorkspaceChoiceDirection.LATER -> state.items + result.page.items.filterNot { it.id == seek.anchor }
        WorkspaceChoiceDirection.EARLIER -> result.page.items + state.items
        else -> result.page.items
    }

internal fun WorkspaceChoiceDirection.isContinuation() = this == WorkspaceChoiceDirection.LATER || this == WorkspaceChoiceDirection.EARLIER

internal fun changedWorkspaceWindow() = AppError.Conflict("Workspaces changed. Refresh the list.")

internal const val WORKSPACE_CHOICE_LIMIT = 300
internal const val WORKSPACE_CHOICE_PAGE_SIZE = 50
