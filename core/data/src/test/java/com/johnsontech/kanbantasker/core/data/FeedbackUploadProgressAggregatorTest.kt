package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.FeedbackUploadProgress
import com.johnsontech.kanbantasker.core.network.FeedbackScreenshotDescriptorWire
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class FeedbackUploadProgressAggregatorTest {
    @Test
    fun `aggregates direct storage progress across screenshots without regressing`() {
        val first = prepared("first", 100)
        val second = prepared("second", 200)
        val updates = mutableListOf<FeedbackUploadProgress>()
        try {
            val aggregator = FeedbackUploadProgressAggregator(listOf(first, second), updates::add)

            aggregator.start()
            aggregator.report("first", 50)
            aggregator.report("second", 100)
            aggregator.report("first", 10)
            aggregator.complete("first")
            aggregator.complete("second")

            assertEquals(0, updates.first().bytesTransferred)
            assertEquals(300, updates.first().totalBytes)
            assertEquals(150, updates[3].bytesTransferred)
            assertEquals(
                FeedbackUploadProgress(300, 300, 2, 2),
                updates.last(),
            )
        } finally {
            first.file.delete()
            second.file.delete()
        }
    }

    private fun prepared(
        id: String,
        size: Int,
    ): PreparedFeedbackScreenshot {
        val file = File.createTempFile("feedback-progress-", ".png")
        file.writeBytes(ByteArray(size))
        return PreparedFeedbackScreenshot(
            file = file,
            descriptor =
                FeedbackScreenshotDescriptorWire(
                    clientAttachmentId = id,
                    displayOrder = 1,
                    fileName = file.name,
                    contentType = "image/png",
                    sizeBytes = size.toLong(),
                    sha256 = id,
                ),
        )
    }
}
