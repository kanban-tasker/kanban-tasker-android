package com.johnsontech.kanbantasker.feature.boards

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.TaskAttachment
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPage
import com.johnsontech.kanbantasker.core.model.TaskAttachmentPageQuery

internal object TaskAttachmentWindowPlan {
    const val LIMIT = 300
    const val PAGE_SIZE = 50

    fun combine(
        current: List<TaskAttachment>,
        page: List<TaskAttachment>,
        preceding: Boolean,
        replace: Boolean,
    ) = when {
        replace -> page
        preceding -> page + current
        else -> current + page
    }.distinctBy { it.id }

    fun hasEarlier(
        current: Boolean,
        page: TaskAttachmentPage,
        preceding: Boolean,
        replace: Boolean,
        droppedHead: Boolean,
    ) = if (preceding) page.page.nextCursor != null else droppedHead || if (replace) page.isAnchoredWindow else current

    fun hasMore(
        current: Boolean,
        nextCursor: String?,
        preceding: Boolean,
        droppedTail: Boolean,
    ) = droppedTail || if (preceding) current else nextCursor != null

    fun isDenied(
        error: AppError,
        unconfirmed: Boolean,
    ) = unconfirmed ||
        error is AppError.Authentication ||
        error is AppError.Access ||
        error is AppError.FeatureDenied ||
        error is AppError.NotFound

    fun shouldRebase(
        error: AppError,
        replace: Boolean,
    ) = error is AppError.Conflict && !replace

    fun shouldConfirmAnchor(
        error: AppError,
        query: TaskAttachmentPageQuery,
    ) = error is AppError.NotFound && query.anchorAttachmentId != null

    fun failedState(
        state: TaskAttachmentWindowState,
        error: AppError,
        retired: Boolean,
        deadline: Long,
    ) = state.copy(
        items = if (retired) emptyList() else state.items,
        totalCount = if (retired) null else state.totalCount,
        collectionVersion = if (retired) null else state.collectionVersion,
        loading = false,
        authorityLost = retired,
        error = error,
        retryNotBeforeMillis = deadline,
    )

    fun survivingNeighbor(
        rows: List<TaskAttachment>,
        protectedIds: Set<Int>,
        missingId: Int?,
    ): Int? {
        val protected = rows.firstOrNull { it.id != missingId && it.id in protectedIds }
        if (protected != null) return protected.id
        val missing = rows.indexOfFirst { it.id == missingId }
        return rows.getOrNull(missing + 1)?.id ?: rows.getOrNull(missing - 1)?.id
    }

    fun retain(
        rows: List<TaskAttachment>,
        protectedIds: Set<Int>,
        preceding: Boolean,
    ): List<TaskAttachment>? {
        if (!rows.map { it.id }.containsAll(protectedIds)) return null
        if (rows.size <= LIMIT) return rows
        val protected = rows.indices.filter { rows[it].id in protectedIds }
        val unprotectedEdge = if (preceding) 0 else rows.lastIndex
        val first = protected.minOrNull() ?: unprotectedEdge
        val last = protected.maxOrNull() ?: first
        if (last - first >= LIMIT) return null
        val earliest = (last - LIMIT + 1).coerceAtLeast(0)
        val latest = minOf(first, rows.size - LIMIT)
        val preferred = if (preceding) 0 else rows.size - LIMIT
        val start = preferred.coerceIn(earliest, latest)
        return rows.subList(start, start + LIMIT).toList()
    }

    fun direction(
        state: TaskAttachmentWindowState,
        firstId: Int,
        lastId: Int,
    ): Boolean? {
        val first = state.items.indexOfFirst { it.id == firstId }
        val last = state.items.indexOfFirst { it.id == lastId }
        return when {
            first < 0 || last < 0 -> null
            state.hasEarlier && first < 8 -> true
            state.hasMore && last >= state.items.size - 8 -> false
            else -> null
        }
    }
}
