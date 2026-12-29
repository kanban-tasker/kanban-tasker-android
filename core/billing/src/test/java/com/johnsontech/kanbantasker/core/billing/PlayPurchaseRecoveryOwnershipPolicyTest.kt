package com.johnsontech.kanbantasker.core.billing

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayPurchaseRecoveryOwnershipPolicyTest {
    @Test
    fun `inactive historical subscription is excluded from recognized ownership`() {
        val inactive =
            PlayPurchaseRecoveryOwnershipPolicy.inactiveOnly(
                inactiveSubscriptions = setOf("personal_monthly"),
                deliveredProducts = emptySet(),
            )

        assertEquals(setOf("personal_monthly"), inactive)
    }

    @Test
    fun `active subscription wins when recovery also contains historical inactive record`() {
        val inactive =
            PlayPurchaseRecoveryOwnershipPolicy.inactiveOnly(
                inactiveSubscriptions = setOf("personal_monthly"),
                deliveredProducts = setOf("personal_monthly"),
            )

        assertEquals(emptySet<String>(), inactive)
    }
}
