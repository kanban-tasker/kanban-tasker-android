package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionPage

internal enum class KoraHistoryDirection {
    NEWEST,
    REFRESH,
    OLDER,
    NEWER,
}

internal data class KoraHistorySeek(
    val anchorId: Long? = null,
    val beforeId: Long? = null,
)

data class KoraHistoryViewport(
    val id: Long,
    val offset: Int,
    val generation: Long = 0,
)

internal data class KoraHistorySnapshot<T>(
    val rows: List<T> = emptyList(),
    val revision: String? = null,
    val totalCount: Int? = null,
    val hasOlder: Boolean = false,
    val hasNewer: Boolean = false,
    val publication: Long = 0,
)

/** Canonical descending keyset interval shared only by the two Kora history consumers. */
internal class KoraHistoryWindow<T>(
    private val identity: (T) -> Long,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    var snapshot = KoraHistorySnapshot<T>()
        private set
    var viewport: KoraHistoryViewport? = null
        private set
    private var retryAt = 0L

    fun reset() {
        snapshot = KoraHistorySnapshot()
        viewport = null
        retryAt = 0
    }

    fun invalidateMetadata() {
        snapshot = snapshot.copy(revision = null, totalCount = null, hasOlder = false, hasNewer = false)
    }

    fun observe(value: KoraHistoryViewport) {
        if (snapshot.rows.any { identity(it) == value.id }) viewport = value
    }

    fun seek(direction: KoraHistoryDirection): KoraHistorySeek =
        when (direction) {
            KoraHistoryDirection.NEWEST -> KoraHistorySeek()
            KoraHistoryDirection.REFRESH -> KoraHistorySeek(anchorId = refreshAnchor())
            KoraHistoryDirection.OLDER -> KoraHistorySeek(anchorId = snapshot.rows.lastOrNull()?.let(identity))
            KoraHistoryDirection.NEWER -> KoraHistorySeek(beforeId = snapshot.rows.firstOrNull()?.let(identity))
        }

    private fun refreshAnchor(): Long? = viewport?.id ?: if (snapshot.hasNewer) snapshot.rows.firstOrNull()?.let(identity) else null

    fun cooldown(): AppError? {
        val remaining = retryAt - clock()
        return if (remaining > 0) AppError.RateLimited(remaining, "Please wait before reading Kora history again.") else null
    }

    fun recordFailure(error: AppError): Boolean {
        if (error is AppError.RateLimited) retryAt = clock() + error.retryAfterMillis
        val denied =
            error is AppError.Authentication || error is AppError.Access || error is AppError.NotFound || error is AppError.FeatureDenied
        if (denied) {
            snapshot = KoraHistorySnapshot(publication = snapshot.publication + 1)
            viewport = null
        }
        return denied
    }

    fun accept(
        page: CollectionPage<T>,
        direction: KoraHistoryDirection,
        seek: KoraHistorySeek,
    ): Outcome<KoraHistorySnapshot<T>> {
        historyPageError(page, direction, snapshot, identity)?.let { return Outcome.Failure(it) }
        val combined = combine(page.items, direction)
        val retained =
            retain(combined, direction)
                ?: return Outcome.Failure(AppError.Conflict("Your visible history changed. Retry from the current position."))
        return if (direction != KoraHistoryDirection.NEWEST &&
            viewport != null &&
            retained.none { identity(it) == viewport?.id }
        ) {
            Outcome.Failure(AppError.Conflict("Your visible history moved while it was loading."))
        } else {
            snapshot = nextSnapshot(page, direction, seek, combined, retained)
            if (direction == KoraHistoryDirection.NEWEST) viewport = null
            retryAt = 0
            Outcome.Success(snapshot)
        }
    }

    fun acknowledgeDeleted(id: Long) {
        val rows = snapshot.rows
        val index = rows.indexOfFirst { identity(it) == id }
        if (index < 0) return
        if (viewport?.id == id) {
            val neighbor = rows.getOrNull(index + 1) ?: rows.getOrNull(index - 1)
            viewport = neighbor?.let { KoraHistoryViewport(identity(it), viewport?.offset ?: 0, viewport?.generation ?: 0) }
        }
        snapshot =
            snapshot.copy(
                rows = rows.filterNot { identity(it) == id },
                totalCount = snapshot.totalCount?.let { (it - 1).coerceAtLeast(0) },
                revision = null,
                publication = snapshot.publication + 1,
            )
    }

    private fun combine(
        incoming: List<T>,
        direction: KoraHistoryDirection,
    ): List<T> =
        when (direction) {
            KoraHistoryDirection.OLDER -> (snapshot.rows + incoming).distinctBy(identity)
            KoraHistoryDirection.NEWER -> (incoming + snapshot.rows).distinctBy(identity)
            else -> incoming
        }

    private fun retain(
        rows: List<T>,
        direction: KoraHistoryDirection,
    ): List<T>? {
        if (rows.size <= LIMIT) return rows
        val visible = viewport?.id?.let { id -> rows.indexOfFirst { identity(it) == id } } ?: -1
        val preferred = if (direction == KoraHistoryDirection.OLDER) rows.size - LIMIT else 0
        val start =
            if (visible <
                0
            ) {
                preferred
            } else {
                preferred.coerceIn((visible - LIMIT + 1).coerceAtLeast(0), visible.coerceAtMost(rows.size - LIMIT))
            }
        val retained = rows.subList(start, start + LIMIT).toList()
        val oldIds = snapshot.rows.map(identity).toSet()
        return retained.takeIf { it.any { row -> identity(row) !in oldIds } }
    }

    private fun nextSnapshot(
        page: CollectionPage<T>,
        direction: KoraHistoryDirection,
        seek: KoraHistorySeek,
        combined: List<T>,
        retained: List<T>,
    ): KoraHistorySnapshot<T> {
        val trimmedNewer = combined.firstOrNull()?.let(identity) != retained.firstOrNull()?.let(identity)
        val trimmedOlder = combined.lastOrNull()?.let(identity) != retained.lastOrNull()?.let(identity)
        val hasOlder = historyHasOlder(direction, snapshot.hasOlder, page.nextCursor, trimmedOlder)
        val hasNewer = historyHasNewer(direction, snapshot.hasNewer, seek.anchorId, page.nextCursor, trimmedNewer)
        return KoraHistorySnapshot(
            retained,
            page.collectionVersion,
            page.totalCount ?: snapshot.totalCount,
            hasOlder,
            hasNewer,
            snapshot.publication + 1,
        )
    }

    companion object {
        const val LIMIT = 300
        const val PAGE_SIZE = 50
    }
}

private fun <T> historyShapeError(
    page: CollectionPage<T>,
    identity: (T) -> Long,
): AppError? {
    val ids = page.items.map(identity)
    val validRows = ids.size <= KoraHistoryWindow.PAGE_SIZE && ids.all { it > 0 } && ids.distinct().size == ids.size
    val validPage = page.collectionVersion.isNotBlank() && page.nextCursor?.isBlank() != true
    val validCount = page.totalCount?.let { it >= ids.size } != false
    return if (validRows && validPage && validCount) null else AppError.Validation("Kora returned an invalid history page.")
}

private fun <T> historyPageError(
    page: CollectionPage<T>,
    direction: KoraHistoryDirection,
    snapshot: KoraHistorySnapshot<T>,
    identity: (T) -> Long,
): AppError? {
    historyShapeError(page, identity)?.let { return it }
    if (direction != KoraHistoryDirection.OLDER && direction != KoraHistoryDirection.NEWER) return null
    return when {
        snapshot.revision != page.collectionVersion ->
            AppError.Conflict("Kora history changed. Refreshing your current position.", code = "paging_collection_changed")
        page.nextCursor != null && page.items.all { row -> snapshot.rows.any { identity(it) == identity(row) } } ->
            AppError.Validation("Kora history did not advance. Retry the current position.", code = "paging_window_not_advanced")
        else -> null
    }
}

private fun historyHasOlder(
    direction: KoraHistoryDirection,
    previous: Boolean,
    cursor: String?,
    trimmed: Boolean,
): Boolean = if (direction == KoraHistoryDirection.NEWER) previous || trimmed else cursor != null || trimmed

private fun historyHasNewer(
    direction: KoraHistoryDirection,
    previous: Boolean,
    anchor: Long?,
    cursor: String?,
    trimmed: Boolean,
): Boolean =
    when (direction) {
        KoraHistoryDirection.NEWEST -> false
        KoraHistoryDirection.REFRESH -> anchor != null
        KoraHistoryDirection.NEWER -> cursor != null || trimmed
        KoraHistoryDirection.OLDER -> previous || trimmed
    }

internal fun shouldRebaseKoraHistory(
    error: AppError,
    viewport: KoraHistoryViewport?,
): Boolean {
    val changed = error is AppError.Conflict && error.code == "paging_collection_changed"
    val moved = error is AppError.Conflict && viewport != null
    return changed || moved
}
