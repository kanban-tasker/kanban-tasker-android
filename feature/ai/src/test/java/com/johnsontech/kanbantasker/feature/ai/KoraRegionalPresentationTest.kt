package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.AiAvailability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KoraRegionalPresentationTest {
    @Test
    fun `regional denial replaces upsell but preserves unrelated error recovery`() {
        val upgrade = AppError.FeatureDenied("Personal required", feature = "ai_assistant")
        val network = AppError.Network("Retry later")
        val denied = listOf(null, "ai_region_unsupported", "ai_region_unverified", "ai_region_check_unavailable")
        for (reason in denied) {
            val region = reason?.let { AiAvailability(false, it, "test") }
            assertNull(regionalKoraError(upgrade, region))
            assertEquals(network, regionalKoraError(network, region))
        }
        assertEquals(upgrade, regionalKoraError(upgrade, AiAvailability(true, null, "test")))
    }
}
