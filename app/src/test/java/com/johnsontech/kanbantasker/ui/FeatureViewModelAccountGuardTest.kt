package com.johnsontech.kanbantasker.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class FeatureViewModelAccountGuardTest {
    private val guard = FeatureViewModelAccountGuard()

    @Test
    fun `first account and recompositions keep the existing feature view models`() {
        assertEquals(FeatureViewModelAccountDecision.KEEP, guard.claim(101))
        assertEquals(FeatureViewModelAccountDecision.KEEP, guard.claim(101))
    }

    @Test
    fun `a different account requires feature view model recreation`() {
        guard.claim(101)

        assertEquals(FeatureViewModelAccountDecision.RECREATE, guard.claim(202))
        assertEquals(FeatureViewModelAccountDecision.RECREATE, guard.claim(202))
        assertEquals(FeatureViewModelAccountDecision.KEEP, guard.claim(101))
    }
}
