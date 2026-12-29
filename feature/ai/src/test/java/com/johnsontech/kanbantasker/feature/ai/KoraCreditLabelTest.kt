package com.johnsontech.kanbantasker.feature.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KoraCreditLabelTest {
    @Test
    fun `unknown balance is loading in both presentations`() {
        assertEquals("Loading…", koraCreditLabel(null))
        assertEquals("Loading…", koraCreditLabel(null, includeAvailableSuffix = true))
    }

    @Test
    fun `known zero remains zero in both presentations`() {
        assertEquals("0 credits", koraCreditLabel(0))
        assertEquals("0 credits available", koraCreditLabel(0, includeAvailableSuffix = true))
    }

    @Test
    fun `known balance retains existing labels`() {
        assertEquals("216 credits", koraCreditLabel(216))
        assertEquals("216 credits available", koraCreditLabel(216, includeAvailableSuffix = true))
    }

    @Test
    fun `unknown balance remains unknown with a reservation`() {
        val state = KoraUiState(pendingReservedCredits = 9)
        assertNull(state.displayedCredits)
        assertEquals("Loading…", koraCreditLabel(state.displayedCredits))
    }

    @Test
    fun `reserved credits keep existing nonnegative calculation`() {
        val state = KoraUiState(creditsRemaining = 216, pendingReservedCredits = 9)
        assertEquals(207, state.displayedCredits)
        assertEquals("207 credits", koraCreditLabel(state.displayedCredits))
        assertEquals("0 credits", koraCreditLabel(state.copy(pendingReservedCredits = 300).displayedCredits))
    }
}
