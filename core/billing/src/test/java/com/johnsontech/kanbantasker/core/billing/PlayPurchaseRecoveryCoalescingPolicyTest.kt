package com.johnsontech.kanbantasker.core.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class PlayPurchaseRecoveryCoalescingPolicyTest {
    @Test
    fun `immediate duplicate recovery uses the completed result`() {
        assertTrue(PlayPurchaseRecoveryCoalescingPolicy.isFresh(10_000L, 11_499L))
    }

    @Test
    fun `scheduled retry performs a fresh recovery`() {
        assertFalse(PlayPurchaseRecoveryCoalescingPolicy.isFresh(10_000L, 11_500L))
    }

    @Test
    fun `clock rollback cannot reuse a future result`() {
        assertFalse(PlayPurchaseRecoveryCoalescingPolicy.isFresh(10_000L, 9_999L))
    }

    @Test
    fun `recovery result is reused only for the same account authority`() {
        val coalescer =
            PlayPurchaseRecoveryCoalescer(
                Clock.fixed(Instant.ofEpochMilli(10_000L), ZoneOffset.UTC),
            )
        val firstAuthority = PlayPurchaseSessionAuthority(accountId = 1, sessionGeneration = 4L)
        val result = PlayPurchaseRecoveryResult()

        coalescer.record(result, firstAuthority)

        assertEquals(result, coalescer.recent(firstAuthority))
        assertNull(coalescer.recent(firstAuthority.copy(accountId = 2)))
        assertNull(coalescer.recent(firstAuthority.copy(sessionGeneration = 5L)))
    }

    @Test
    fun `an empty scan cannot stand in for other work or an unavailable catalog`() {
        val cache = PlayPurchaseRecoveryCoalescer(Clock.fixed(Instant.ofEpochMilli(10_000L), ZoneOffset.UTC))
        val owner = PlayPurchaseSessionAuthority(accountId = 1, sessionGeneration = 4L)
        val scan = PlayPurchaseRecoveryResult()
        cache.record(scan, owner)
        assertNull(cache.recent(owner, RecoveryWork(reconcileAcknowledgedSubscriptions = true)))
        assertNull(cache.recent(owner, RecoveryWork(refreshOverview = true)))
        assertEquals(scan, cache.recent(owner))
        cache.record(PlayPurchaseRecoveryResult(unavailableMessage = "Not ready"), owner)
        assertNull(cache.recent(owner))
    }

    @Test
    fun `clearing the coalescer forces a fresh recovery`() {
        val coalescer =
            PlayPurchaseRecoveryCoalescer(
                Clock.fixed(Instant.ofEpochMilli(10_000L), ZoneOffset.UTC),
            )
        val authority = PlayPurchaseSessionAuthority(accountId = 1, sessionGeneration = 4L)
        coalescer.record(PlayPurchaseRecoveryResult(), authority)

        coalescer.clear()

        assertNull(coalescer.recent(authority))
    }
}
