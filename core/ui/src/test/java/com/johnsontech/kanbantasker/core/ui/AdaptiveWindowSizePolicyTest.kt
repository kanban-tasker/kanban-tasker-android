package com.johnsontech.kanbantasker.core.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveWindowSizePolicyTest {
    @Test
    fun `compact width ends immediately before 600 dp`() {
        assertEquals(AdaptiveWindowWidthClass.COMPACT, AdaptiveWindowSizePolicy.widthClass(0.dp))
        assertEquals(AdaptiveWindowWidthClass.COMPACT, AdaptiveWindowSizePolicy.widthClass(599.dp))
    }

    @Test
    fun `medium width spans 600 through 839 dp`() {
        assertEquals(AdaptiveWindowWidthClass.MEDIUM, AdaptiveWindowSizePolicy.widthClass(600.dp))
        assertEquals(AdaptiveWindowWidthClass.MEDIUM, AdaptiveWindowSizePolicy.widthClass(839.dp))
    }

    @Test
    fun `expanded width begins at 840 dp`() {
        assertEquals(AdaptiveWindowWidthClass.EXPANDED, AdaptiveWindowSizePolicy.widthClass(840.dp))
        assertEquals(AdaptiveWindowWidthClass.EXPANDED, AdaptiveWindowSizePolicy.widthClass(1_600.dp))
    }
}
