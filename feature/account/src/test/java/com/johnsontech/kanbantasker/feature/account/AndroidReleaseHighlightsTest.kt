package com.johnsontech.kanbantasker.feature.account

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidReleaseHighlightsTest {
    @Test
    fun freshInstallDoesNotPrompt() {
        assertFalse(AndroidReleaseHighlights.shouldShowAfterUpgrade(null, 100, 100))
    }

    @Test
    fun upgradeIncludesVersionsThatDidNotYetTrackReleaseNotes() {
        assertTrue(AndroidReleaseHighlights.shouldShowAfterUpgrade(null, 100, 200))
        assertTrue(AndroidReleaseHighlights.shouldShowAfterUpgrade("older-release", 100, 200))
    }

    @Test
    fun laterBuildsDoNotRepeatTheSameAnnouncement() {
        assertFalse(AndroidReleaseHighlights.shouldShowAfterUpgrade(AndroidReleaseHighlights.ID, 100, 300))
    }
}
