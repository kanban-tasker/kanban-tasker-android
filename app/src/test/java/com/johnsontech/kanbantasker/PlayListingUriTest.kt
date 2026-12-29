package com.johnsontech.kanbantasker

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayListingUriTest {
    @Test
    fun `Play listing uses the current application identity for primary and fallback destinations`() {
        val applicationId = "com.johnsontech.kanbantasker.staging"

        assertEquals(
            "market://details?id=com.johnsontech.kanbantasker.staging",
            playListingMarketUri(applicationId),
        )
        assertEquals(
            "https://play.google.com/store/apps/details?id=com.johnsontech.kanbantasker.staging",
            playListingWebUrl(applicationId),
        )
    }
}
