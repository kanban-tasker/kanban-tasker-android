package com.johnsontech.kanbantasker.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotConfig
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotSelection
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(AndroidJUnit4::class)
class FeedbackScreenshotPreparerInstrumentedTest {
    @Test
    fun reencodingRemovesSourceJpegMetadata() =
        runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()
            val source = File(context.cacheDir, "feedback-source-with-metadata.jpg")
            check(source.parentFile?.let { it.isDirectory || it.mkdirs() } == true) {
                "Unable to create the test cache directory."
            }
            source.writeBytes(jpegWithCommentMetadata(METADATA_MARKER))
            assertTrue(source.readBytes().containsSequence(METADATA_MARKER))

            val preparer = FeedbackScreenshotPreparer(context)
            val prepared =
                preparer
                    .prepare(
                        submissionId = "metadata-removal-test",
                        selections = listOf(FeedbackScreenshotSelection(Uri.fromFile(source).toString())),
                        config = screenshotConfig(),
                    ).single()

            try {
                val sanitized = prepared.file.readBytes()
                assertFalse(sanitized.containsSequence(METADATA_MARKER))
                assertNotNull(BitmapFactory.decodeByteArray(sanitized, 0, sanitized.size))
            } finally {
                preparer.clean("metadata-removal-test")
                source.delete()
            }
        }

    private fun jpegWithCommentMetadata(marker: ByteArray): ByteArray {
        val encoded =
            ByteArrayOutputStream().use { output ->
                Bitmap
                    .createBitmap(32, 32, Bitmap.Config.ARGB_8888)
                    .apply { eraseColor(Color.BLUE) }
                    .let { bitmap ->
                        try {
                            check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output))
                            output.toByteArray()
                        } finally {
                            bitmap.recycle()
                        }
                    }
            }
        val segmentLength = marker.size + 2
        val commentSegment =
            byteArrayOf(
                0xFF.toByte(),
                0xFE.toByte(),
                (segmentLength shr 8).toByte(),
                segmentLength.toByte(),
            ) + marker
        return encoded.copyOfRange(0, 2) + commentSegment + encoded.copyOfRange(2, encoded.size)
    }

    private fun screenshotConfig() =
        FeedbackScreenshotConfig(
            enabled = true,
            available = true,
            maxImages = 3,
            maxImageSizeBytes = 5 * 1024 * 1024,
            maxTotalSizeBytes = 15 * 1024 * 1024,
            acceptedContentTypes = listOf("image/jpeg"),
        )

    private fun ByteArray.containsSequence(sequence: ByteArray): Boolean =
        indices.any { start ->
            start + sequence.size <= size && sequence.indices.all { offset -> this[start + offset] == sequence[offset] }
        }

    companion object {
        private val METADATA_MARKER = "Exif user-comment: location=private".toByteArray()
    }
}
