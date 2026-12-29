package com.johnsontech.kanbantasker.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StoreScreenshotFrameReporterTest {
    private val captureId = "a".repeat(32)

    @Test
    fun `formats measured phone tablet and zero insets with every exact story`() {
        for (story in StoreScreenshotStory.entries) {
            for ((width, height) in listOf(1080 to 1920, 1920 to 1080)) {
                for (insets in listOf(listOf(0, 63, 0, 126), listOf(0, 72, 0, 24), listOf(80, 36, 48, 0), List(4) { 0 })) {
                    assertEquals(
                        "capture-v1 id=$captureId story=${story.wireValue} width=$width height=$height insets=${insets.joinToString(",")}",
                        formatStoreScreenshotFrame(captureId, story, width, height, intArrayOf(0, 0), insets),
                    )
                }
            }
        }
    }

    @Test
    fun `rejects invalid capture identity`() {
        for (invalid in listOf(null, "", "a".repeat(31), "a".repeat(33), "A".repeat(32), "g".repeat(32), "$captureId\n")) {
            assertNull(formatStoreScreenshotFrame(invalid, StoreScreenshotStory.BOARD, 1080, 1920, intArrayOf(0, 0), List(4) { 0 }))
        }
    }

    @Test
    fun `rejects offset roots malformed locations and nonpositive dimensions`() {
        for (location in listOf(intArrayOf(1, 0), intArrayOf(0, -1), intArrayOf(), intArrayOf(0), intArrayOf(0, 0, 0))) {
            assertNull(formatStoreScreenshotFrame(captureId, StoreScreenshotStory.BOARD, 1080, 1920, location, List(4) { 0 }))
        }
        for ((width, height) in listOf(0 to 1920, 1080 to 0, -1 to 1920, 1080 to -1)) {
            assertNull(formatStoreScreenshotFrame(captureId, StoreScreenshotStory.BOARD, width, height, intArrayOf(0, 0), List(4) { 0 }))
        }
    }

    @Test
    fun `rejects invalid insets or no remaining content without integer overflow`() {
        for (insets in listOf(
            emptyList(),
            listOf(0, 0, 0),
            listOf(-1, 0, 0, 0),
            listOf(1080, 0, 0, 0),
            listOf(0, 960, 0, 960),
            listOf(Int.MAX_VALUE, 0, Int.MAX_VALUE, 0),
        )) {
            assertNull(formatStoreScreenshotFrame(captureId, StoreScreenshotStory.BOARD, 1080, 1920, intArrayOf(0, 0), insets))
        }
    }
}
