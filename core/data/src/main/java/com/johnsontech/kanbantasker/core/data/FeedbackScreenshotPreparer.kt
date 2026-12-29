package com.johnsontech.kanbantasker.core.data

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotConfig
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotSelection
import com.johnsontech.kanbantasker.core.network.FeedbackScreenshotDescriptorWire
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FeedbackScreenshotPreparer
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        init {
            File(context.noBackupFilesDir, "feedback_uploads").deleteRecursively()
        }

        suspend fun prepare(
            submissionId: String,
            selections: List<FeedbackScreenshotSelection>,
            config: FeedbackScreenshotConfig,
        ): List<PreparedFeedbackScreenshot> =
            withContext(Dispatchers.IO) {
                FeedbackScreenshotPolicy.validateSelectionCount(selections.size, config)
                val folder = File(context.noBackupFilesDir, "feedback_uploads/$submissionId").apply { mkdirs() }
                val result =
                    runCatching {
                        val prepared =
                            selections.mapIndexed { index, selection ->
                                prepareOne(folder, index, Uri.parse(selection.contentUri), config)
                            }
                        FeedbackScreenshotPolicy.validatePrepared(prepared, config)
                        prepared
                    }
                if (result.isFailure) folder.deleteRecursively()
                result.getOrThrow()
            }

        fun clean(submissionId: String) {
            File(context.noBackupFilesDir, "feedback_uploads/$submissionId").deleteRecursively()
        }

        private fun prepareOne(
            folder: File,
            index: Int,
            uri: Uri,
            config: FeedbackScreenshotConfig,
        ): PreparedFeedbackScreenshot {
            val bitmap = decodeBounded(context.contentResolver, uri)
            try {
                val identity = UUID.randomUUID().toString()
                val encoded = encodeSanitized(bitmap, folder, identity, config)
                val hash = encoded.file.inputStream().use(::sha256)
                return PreparedFeedbackScreenshot(
                    file = encoded.file,
                    descriptor =
                        FeedbackScreenshotDescriptorWire(
                            clientAttachmentId = identity,
                            displayOrder = index + 1,
                            fileName = encoded.file.name,
                            contentType = encoded.contentType,
                            sizeBytes = encoded.file.length(),
                            sha256 = hash,
                        ),
                )
            } finally {
                bitmap.recycle()
            }
        }

        private fun encodeSanitized(
            source: Bitmap,
            folder: File,
            identity: String,
            config: FeedbackScreenshotConfig,
        ): EncodedScreenshot {
            val accepted = config.acceptedContentTypes.map(String::lowercase).toSet()
            var encoding = initialEncoding(source, folder, identity, accepted)
            try {
                while (!writeWithinLimit(encoding, config.maxImageSizeBytes)) {
                    encoding = reduceEncoding(encoding, source, folder, identity, accepted)
                }
                return EncodedScreenshot(encoding.output, encoding.format.contentType)
            } finally {
                if (encoding.bitmap !== source) encoding.bitmap.recycle()
            }
        }

        private fun initialEncoding(
            source: Bitmap,
            folder: File,
            identity: String,
            accepted: Set<String>,
        ): ScreenshotEncoding {
            val format = selectFormat(source, accepted)
            val bitmap = if (format == ScreenshotFormat.JPEG && source.hasAlpha()) flatten(source) else source
            return ScreenshotEncoding(
                bitmap = bitmap,
                format = format,
                quality = INITIAL_JPEG_QUALITY,
                output = outputFile(folder, identity, format),
            )
        }

        private fun writeWithinLimit(
            encoding: ScreenshotEncoding,
            maxSizeBytes: Long,
        ): Boolean {
            writeBitmap(encoding.bitmap, encoding.output, encoding.format, encoding.quality)
            return encoding.output.length() <= maxSizeBytes
        }

        private fun reduceEncoding(
            current: ScreenshotEncoding,
            source: Bitmap,
            folder: File,
            identity: String,
            accepted: Set<String>,
        ): ScreenshotEncoding {
            val resized =
                resize(current.bitmap)
                    ?: throw IllegalArgumentException("A screenshot could not be reduced below the upload limit.")
            if (current.bitmap !== source) current.bitmap.recycle()
            return if (current.format == ScreenshotFormat.PNG && JPEG_CONTENT_TYPE in accepted) {
                val flattened = flatten(resized)
                resized.recycle()
                current.output.delete()
                ScreenshotEncoding(
                    bitmap = flattened,
                    format = ScreenshotFormat.JPEG,
                    quality = current.quality,
                    output = outputFile(folder, identity, ScreenshotFormat.JPEG),
                )
            } else {
                current.copy(
                    bitmap = resized,
                    quality = (current.quality - JPEG_QUALITY_STEP).coerceAtLeast(MIN_JPEG_QUALITY),
                )
            }
        }

        private fun selectFormat(
            bitmap: Bitmap,
            accepted: Set<String>,
        ): ScreenshotFormat =
            when {
                bitmap.hasAlpha() && PNG_CONTENT_TYPE in accepted -> ScreenshotFormat.PNG
                JPEG_CONTENT_TYPE in accepted -> ScreenshotFormat.JPEG
                PNG_CONTENT_TYPE in accepted -> ScreenshotFormat.PNG
                else -> throw IllegalArgumentException("The server does not accept a supported sanitized image format.")
            }

        private fun outputFile(
            folder: File,
            identity: String,
            format: ScreenshotFormat,
        ) = File(folder, "feedback-$identity.${format.extension}")

        private fun writeBitmap(
            bitmap: Bitmap,
            output: File,
            format: ScreenshotFormat,
            quality: Int,
        ) {
            FileOutputStream(output, false).use { stream ->
                check(bitmap.compress(format.compressFormat, quality, stream)) {
                    "The screenshot could not be sanitized."
                }
            }
        }

        private fun resize(bitmap: Bitmap): Bitmap? {
            if (bitmap.width <= MIN_DIMENSION || bitmap.height <= MIN_DIMENSION) return null
            val width = (bitmap.width * RESIZE_FACTOR).toInt().coerceAtLeast(MIN_DIMENSION)
            val height = (bitmap.height * RESIZE_FACTOR).toInt().coerceAtLeast(MIN_DIMENSION)
            return Bitmap.createScaledBitmap(bitmap, width, height, true)
        }

        private fun flatten(source: Bitmap): Bitmap {
            val flattened = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            Canvas(flattened).apply {
                drawColor(Color.WHITE)
                drawBitmap(source, 0f, 0f, null)
            }
            return flattened
        }

        private fun decodeBounded(
            resolver: ContentResolver,
            uri: Uri,
        ): Bitmap {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "The selected screenshot is no longer available." }
                BitmapFactory.decodeStream(input, null, bounds)
            }
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "The selected screenshot is invalid." }
            val options =
                BitmapFactory.Options().apply {
                    inSampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight)
                }
            return resolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "The selected screenshot is no longer available." }
                requireNotNull(BitmapFactory.decodeStream(input, null, options)) {
                    "The selected screenshot is corrupt or unsupported."
                }
            }
        }

        companion object {
            private const val MAX_DECODED_PIXELS = 12_000_000L
            private const val INITIAL_JPEG_QUALITY = 94
            private const val MIN_JPEG_QUALITY = 70
            private const val JPEG_QUALITY_STEP = 8
            private const val RESIZE_FACTOR = 0.82
            private const val MIN_DIMENSION = 320
            private const val PNG_CONTENT_TYPE = "image/png"
            private const val JPEG_CONTENT_TYPE = "image/jpeg"

            internal fun calculateSampleSize(
                width: Int,
                height: Int,
            ): Int {
                var sample = 1
                while ((width / sample).toLong() * (height / sample) > MAX_DECODED_PIXELS) {
                    sample *= 2
                }
                return sample
            }

            private fun sha256(input: java.io.InputStream): String {
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
                return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
            }
        }
    }

data class PreparedFeedbackScreenshot(
    val file: File,
    val descriptor: FeedbackScreenshotDescriptorWire,
)

internal object FeedbackScreenshotPolicy {
    fun validateSelectionCount(
        count: Int,
        config: FeedbackScreenshotConfig,
    ) {
        require(config.enabled && config.available) { "Feedback screenshots are currently unavailable." }
        require(count <= minOf(config.maxImages, 3)) {
            "Feedback can include up to ${minOf(config.maxImages, 3)} screenshots."
        }
    }

    fun validatePrepared(
        screenshots: List<PreparedFeedbackScreenshot>,
        config: FeedbackScreenshotConfig,
    ) {
        require(screenshots.sumOf { it.file.length() } <= config.maxTotalSizeBytes) {
            "Selected screenshots exceed the total upload limit."
        }
        require(screenshots.map { it.descriptor.sha256 }.distinct().size == screenshots.size) {
            "The same screenshot was selected more than once."
        }
    }
}

private data class EncodedScreenshot(
    val file: File,
    val contentType: String,
)

private data class ScreenshotEncoding(
    val bitmap: Bitmap,
    val format: ScreenshotFormat,
    val quality: Int,
    val output: File,
)

private enum class ScreenshotFormat(
    val contentType: String,
    val extension: String,
    val compressFormat: Bitmap.CompressFormat,
) {
    PNG("image/png", "png", Bitmap.CompressFormat.PNG),
    JPEG("image/jpeg", "jpg", Bitmap.CompressFormat.JPEG),
}
