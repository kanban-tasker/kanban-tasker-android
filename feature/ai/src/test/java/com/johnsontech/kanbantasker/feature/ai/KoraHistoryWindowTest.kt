package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.CollectionPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KoraHistoryWindowTest {
    @Test
    fun `one thousand long identities remain reachable both ways within three hundred rows`() {
        val window = KoraHistoryWindow<Long>({ it })
        accept(window, KoraHistoryDirection.NEWEST)
        val visited = window.snapshot.rows.toMutableSet()
        while (window.snapshot.hasOlder) {
            window.observe(KoraHistoryViewport(window.snapshot.rows.last(), 7))
            accept(window, KoraHistoryDirection.OLDER)
            visited.addAll(window.snapshot.rows)
            assertTrue(window.snapshot.rows.size <= 300)
            assertEquals(1000, window.snapshot.totalCount)
        }
        assertEquals(1000, visited.size)
        assertTrue(window.snapshot.hasNewer)
        while (window.snapshot.hasNewer) {
            window.observe(KoraHistoryViewport(window.snapshot.rows.first(), 7))
            accept(window, KoraHistoryDirection.NEWER)
            assertTrue(window.snapshot.rows.size <= 300)
        }
        assertEquals(BASE + 1000, window.snapshot.rows.first())
        assertTrue(window.snapshot.hasOlder)
    }

    @Test
    fun `explicit newest read retires old bookmark before post-action refresh`() {
        val window = KoraHistoryWindow<Long>({ it })
        accept(window, KoraHistoryDirection.NEWEST)
        window.observe(KoraHistoryViewport(BASE + 975, 19, 3))
        accept(window, KoraHistoryDirection.NEWEST)
        assertNull(window.viewport)
        assertNull(window.seek(KoraHistoryDirection.REFRESH).anchorId)
        accept(window, KoraHistoryDirection.REFRESH)
        assertFalse(window.snapshot.hasNewer)
        assertEquals(BASE + 1000, window.snapshot.rows.first())
    }

    @Test
    fun `latest observed row is protected when a held incoming page is published`() {
        val window = KoraHistoryWindow<Long>({ it })
        accept(window, KoraHistoryDirection.NEWEST)
        repeat(5) { accept(window, KoraHistoryDirection.OLDER) }
        val seek = window.seek(KoraHistoryDirection.OLDER)
        val page = page(seek, KoraHistoryDirection.OLDER)
        val latest = KoraHistoryViewport(window.snapshot.rows[30], 19, 8)
        window.observe(latest)
        assertTrue(window.accept(page, KoraHistoryDirection.OLDER, seek) is Outcome.Success)
        assertTrue(latest.id in window.snapshot.rows)
        assertEquals(latest, window.viewport)
        assertEquals(300, window.snapshot.rows.size)
    }

    @Test
    fun `protected first row vetoes eviction without changing the old window`() {
        val window = KoraHistoryWindow<Long>({ it })
        accept(window, KoraHistoryDirection.NEWEST)
        repeat(6) { accept(window, KoraHistoryDirection.OLDER) }
        window.observe(KoraHistoryViewport(window.snapshot.rows.first(), 11))
        val old = window.snapshot
        val seek = window.seek(KoraHistoryDirection.OLDER)
        assertTrue(window.accept(page(seek, KoraHistoryDirection.OLDER), KoraHistoryDirection.OLDER, seek) is Outcome.Failure)
        assertEquals(old, window.snapshot)
    }

    @Test
    fun `changed revision is rejected until a coherent refresh`() {
        val window = KoraHistoryWindow<Long>({ it })
        accept(window, KoraHistoryDirection.NEWEST)
        window.observe(KoraHistoryViewport(BASE + 975, 7))
        val seek = window.seek(KoraHistoryDirection.OLDER)
        val old = window.snapshot
        val changed = page(seek, KoraHistoryDirection.OLDER).copy(collectionVersion = "revision-2")
        assertTrue(window.accept(changed, KoraHistoryDirection.OLDER, seek) is Outcome.Failure)
        assertEquals(old, window.snapshot)
        val refresh = window.seek(KoraHistoryDirection.REFRESH)
        val accepted = page(refresh, KoraHistoryDirection.REFRESH).copy(collectionVersion = "revision-2")
        assertTrue(window.accept(accepted, KoraHistoryDirection.REFRESH, refresh) is Outcome.Success)
        assertEquals("revision-2", window.snapshot.revision)
        assertTrue(BASE + 975 in window.snapshot.rows)
    }

    @Test
    fun `ordinary read failure retains rows while denied authority retires them`() {
        val window = KoraHistoryWindow<Long>({ it })
        accept(window, KoraHistoryDirection.NEWEST)
        val old = window.snapshot
        assertFalse(window.recordFailure(AppError.Network("Temporarily unavailable")))
        assertEquals(old, window.snapshot)
        assertTrue(window.recordFailure(AppError.Access("Denied")))
        assertTrue(window.snapshot.rows.isEmpty())
        assertNull(window.snapshot.revision)
        assertNull(window.snapshot.totalCount)
    }

    @Test
    fun `cooldown blocks until exact deadline and success retires it`() {
        var now = 10L
        val window = KoraHistoryWindow<Long>({ it }, { now })
        window.recordFailure(AppError.RateLimited(1000))
        now = 1009
        assertTrue(window.cooldown() is AppError.RateLimited)
        now = 1010
        assertNull(window.cooldown())
        accept(window, KoraHistoryDirection.NEWEST)
        assertNull(window.cooldown())
    }

    @Test
    fun `acknowledged deletion decrements only once and keeps a neighboring real bookmark`() {
        val window = KoraHistoryWindow<Long>({ it })
        accept(window, KoraHistoryDirection.NEWEST)
        window.observe(KoraHistoryViewport(BASE + 975, 7, 3))
        window.acknowledgeDeleted(BASE + 975)
        assertEquals(BASE + 974, window.viewport?.id)
        assertEquals(7, window.viewport?.offset)
        assertEquals(3L, window.viewport?.generation)
        assertEquals(999, window.snapshot.totalCount)
        assertNull(window.snapshot.revision)
        window.acknowledgeDeleted(BASE + 975)
        assertEquals(999, window.snapshot.totalCount)
    }

    @Test
    fun `repeated inclusive boundary with continuation cannot masquerade as progress`() {
        val window = KoraHistoryWindow<Long>({ it })
        accept(window, KoraHistoryDirection.NEWEST)
        val old = window.snapshot
        val seek = window.seek(KoraHistoryDirection.OLDER)
        val response = CollectionPage(listOf(requireNotNull(seek.anchorId)), "unchanged", "revision-1", 1000)
        assertTrue(window.accept(response, KoraHistoryDirection.OLDER, seek) is Outcome.Failure)
        assertEquals(old, window.snapshot)
    }

    @Test
    fun `invalid duplicate oversized and too small count responses cannot publish`() {
        val window = KoraHistoryWindow<Long>({ it })
        val invalid =
            listOf(
                CollectionPage(listOf(1L, 1L), null, "revision-1", 2),
                CollectionPage((1L..51L).toList(), null, "revision-1", 51),
                CollectionPage(listOf(1L, 2L), null, "revision-1", 1),
            )
        invalid.forEach { response ->
            assertTrue(window.accept(response, KoraHistoryDirection.NEWEST, KoraHistorySeek()) is Outcome.Failure)
        }
        assertTrue(window.snapshot.rows.isEmpty())
    }

    private fun accept(
        window: KoraHistoryWindow<Long>,
        direction: KoraHistoryDirection,
    ) {
        val seek = window.seek(direction)
        assertTrue(window.accept(page(seek, direction), direction, seek) is Outcome.Success)
    }

    private fun page(
        seek: KoraHistorySeek,
        direction: KoraHistoryDirection,
    ): CollectionPage<Long> {
        val all = (1L..1000L).map { BASE + it }.asReversed()
        val candidates =
            if (direction == KoraHistoryDirection.NEWER) {
                all.filter { it > requireNotNull(seek.beforeId) }.takeLast(50)
            } else {
                all.filter { seek.anchorId == null || it <= seek.anchorId }.take(50)
            }
        val hasMore =
            if (direction == KoraHistoryDirection.NEWER) {
                candidates.firstOrNull()?.let { it < all.first() } == true
            } else {
                candidates.lastOrNull()?.let { it > all.last() } == true
            }
        return CollectionPage(candidates, if (hasMore) "protected-cursor" else null, "revision-1", 1000)
    }

    companion object {
        private const val BASE = 4_000_000_000L
    }
}
