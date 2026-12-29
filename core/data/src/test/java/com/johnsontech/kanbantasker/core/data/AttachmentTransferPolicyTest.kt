package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotConfig
import com.johnsontech.kanbantasker.core.network.FeedbackScreenshotDescriptorWire
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AttachmentTransferPolicyTest {
    @Test
    fun `attachment file names cannot escape the managed transfer directory`() {
        assertEquals("secret.txt", AttachmentTransferStore.sanitizeFileName("../folder/secret.txt"))
        assertEquals("attachment", AttachmentTransferStore.sanitizeFileName("\u0000"))
        assertEquals("attachment", AttachmentTransferStore.sanitizeFileName(".."))
        assertEquals(180, AttachmentTransferStore.sanitizeFileName("a".repeat(400)).length)
    }

    @Test
    fun `feedback selection count is capped at three`() {
        assertThrows(IllegalArgumentException::class.java) {
            FeedbackScreenshotPolicy.validateSelectionCount(4, screenshotConfig())
        }
    }

    @Test
    fun `feedback screenshots are deduplicated by sanitized content hash`() {
        val first = prepared("one.png", "a".repeat(64))
        val duplicate = prepared("two.png", "a".repeat(64))

        assertThrows(IllegalArgumentException::class.java) {
            FeedbackScreenshotPolicy.validatePrepared(listOf(first, duplicate), screenshotConfig())
        }
    }

    @Test
    fun `large images decode with a bounded pixel count`() {
        val sample = FeedbackScreenshotPreparer.calculateSampleSize(12_000, 12_000)
        assertEquals(4, sample)
    }

    @Test
    fun `upload progress is monotonic and throttled`() {
        val reported = mutableListOf<Long>()
        val reporter = TransferProgressReporter(1024L * 1024) { sent, _ -> reported += sent }

        reporter.report(8 * 1024)
        reporter.report(256 * 1024)
        reporter.report(128 * 1024)
        reporter.report(512 * 1024)
        reporter.report(1024L * 1024)

        assertEquals(listOf(256L * 1024, 512L * 1024, 1024L * 1024), reported)
        assertTrue(reported.zipWithNext().all { (first, second) -> second >= first })
    }

    private fun prepared(
        name: String,
        hash: String,
    ): PreparedFeedbackScreenshot {
        val file = File.createTempFile(name, ".tmp").apply { writeBytes(ByteArray(12)) }
        file.deleteOnExit()
        return PreparedFeedbackScreenshot(
            file,
            FeedbackScreenshotDescriptorWire("id-$name", 1, name, "image/png", 12, hash),
        )
    }

    private fun screenshotConfig() =
        FeedbackScreenshotConfig(
            enabled = true,
            available = true,
            maxImages = 3,
            maxImageSizeBytes = 5 * 1024 * 1024,
            maxTotalSizeBytes = 15 * 1024 * 1024,
            acceptedContentTypes = listOf("image/png", "image/jpeg", "image/webp"),
        )
}
