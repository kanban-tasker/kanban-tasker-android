package com.johnsontech.kanbantasker.core.billing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayPurchaseDeliveryTestStatePolicyTest {
    @Test
    fun `armed delivery pauses after durable outbox write`() {
        val transition =
            PlayPurchaseDeliveryTestStatePolicy.beforeVerification(
                gateState(PlayPurchaseDeliveryTestState.ARMED),
                PRODUCT_ID,
            )

        assertEquals(PlayPurchaseDeliveryTestState.PAUSED, transition.state.state)
        assertEquals(PRODUCT_ID, transition.state.productId)
        assertTrue(transition.pause)
    }

    @Test
    fun `armed delivery ignores other products`() {
        val armed = gateState(PlayPurchaseDeliveryTestState.ARMED)

        val transition = PlayPurchaseDeliveryTestStatePolicy.beforeVerification(armed, "personal_monthly")

        assertEquals(armed, transition.state)
        assertFalse(transition.pause)
    }

    @Test
    fun `process recreation resumes once and completion returns to idle`() {
        val resumed =
            PlayPurchaseDeliveryTestStatePolicy.beforeVerification(
                gateState(PlayPurchaseDeliveryTestState.PAUSED),
                PRODUCT_ID,
            )

        assertEquals(PlayPurchaseDeliveryTestState.RESUMED, resumed.state.state)
        assertFalse(resumed.pause)
        assertEquals(
            PlayPurchaseDeliveryTestGateState(PlayPurchaseDeliveryTestState.IDLE),
            PlayPurchaseDeliveryTestStatePolicy.afterVerification(resumed.state, PRODUCT_ID),
        )
        assertEquals(
            PlayPurchaseDeliveryTestState.IDLE,
            PlayPurchaseDeliveryTestStatePolicy
                .beforeVerification(PlayPurchaseDeliveryTestGateState(PlayPurchaseDeliveryTestState.IDLE), PRODUCT_ID)
                .state
                .state,
        )
    }

    private fun gateState(state: PlayPurchaseDeliveryTestState) = PlayPurchaseDeliveryTestGateState(state, PRODUCT_ID)

    private companion object {
        const val PRODUCT_ID = "ai_credits_500"
    }
}
