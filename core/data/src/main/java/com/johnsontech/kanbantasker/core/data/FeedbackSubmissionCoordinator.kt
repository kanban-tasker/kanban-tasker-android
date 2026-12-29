package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.model.FeedbackDraft
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotConfig
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotSelection
import com.johnsontech.kanbantasker.core.model.FeedbackUploadProgress
import com.johnsontech.kanbantasker.core.model.UserFeedback
import com.johnsontech.kanbantasker.core.network.CreateFeedbackSubmissionRequest
import com.johnsontech.kanbantasker.core.network.DirectStorageClient
import com.johnsontech.kanbantasker.core.network.DirectStorageException
import com.johnsontech.kanbantasker.core.network.FeedbackScreenshotConfigWire
import com.johnsontech.kanbantasker.core.network.FeedbackSubmissionWire
import com.johnsontech.kanbantasker.core.network.FeedbackUploadTargetWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.StorageLinkExpiredException
import com.johnsontech.kanbantasker.core.network.StorageUploadRequest
import kotlinx.coroutines.delay
import retrofit2.HttpException
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FeedbackSubmissionCoordinator
    @Inject
    constructor(
        private val api: KanbanApiService,
        private val storage: DirectStorageClient,
        private val preparer: FeedbackScreenshotPreparer,
    ) {
        suspend fun config(): FeedbackScreenshotConfig = api.feedbackConfig().toDomain()

        suspend fun submit(
            draft: FeedbackDraft,
            selections: List<FeedbackScreenshotSelection>,
            onUploadProgress: (FeedbackUploadProgress) -> Unit,
        ): UserFeedback {
            val submissionId = UUID.randomUUID().toString()
            val prepared =
                if (selections.isEmpty()) {
                    emptyList()
                } else {
                    preparer.prepare(submissionId, selections, config())
                }
            val request = draft.toSubmissionRequest(submissionId, prepared)
            val progress = FeedbackUploadProgressAggregator(prepared, onUploadProgress)
            progress.start()
            var submission: FeedbackSubmissionWire? = null
            val uploadResult =
                runCatching {
                    val created = retryTransient { api.createFeedbackSubmission(request) }
                    submission = created
                    uploadAllWithRefresh(request, created, prepared, progress)
                    created
                }
            if (uploadResult.isFailure) {
                submission?.let { runCatching { api.cancelFeedbackSubmission(it.feedbackId) } }
                preparer.clean(submissionId)
            }
            val activeSubmission = uploadResult.getOrThrow()
            try {
                return retryTransient { api.completeFeedbackSubmission(activeSubmission.feedbackId) }
            } finally {
                // Completion is idempotent, but a lost response can mean the server already finalized it.
                // Do not cancel ambiguous completion state; the server has bounded stale-state cleanup.
                preparer.clean(submissionId)
            }
        }

        private suspend fun uploadAllWithRefresh(
            request: CreateFeedbackSubmissionRequest,
            initial: FeedbackSubmissionWire,
            prepared: List<PreparedFeedbackScreenshot>,
            progress: FeedbackUploadProgressAggregator,
        ) {
            if (prepared.isEmpty()) return
            try {
                uploadAll(initial, prepared, progress)
            } catch (_: StorageLinkExpiredException) {
                uploadAll(retryTransient { api.createFeedbackSubmission(request) }, prepared, progress)
            }
        }

        private suspend fun uploadAll(
            submission: FeedbackSubmissionWire,
            prepared: List<PreparedFeedbackScreenshot>,
            progress: FeedbackUploadProgressAggregator,
        ) {
            val targets = submission.uploads.associateBy(FeedbackUploadTargetWire::clientAttachmentId)
            prepared.forEach { screenshot ->
                val target =
                    requireNotNull(targets[screenshot.descriptor.clientAttachmentId]) {
                        "The feedback upload session did not include every screenshot."
                    }
                uploadTarget(screenshot, target, progress)
            }
        }

        private suspend fun uploadTarget(
            screenshot: PreparedFeedbackScreenshot,
            target: FeedbackUploadTargetWire,
            progress: FeedbackUploadProgressAggregator,
        ) {
            retryTransient(stopOnExpiredLink = true) {
                storage.upload(
                    request =
                        StorageUploadRequest(
                            file = screenshot.file,
                            uploadUrl = target.uploadUrl,
                            requiredHeaders = target.requiredHeaders,
                            transferMode = "single",
                            blockSizeBytes = screenshot.file.length().toInt(),
                            blockConcurrency = 1,
                        ),
                    onProgress = { transferred, _ ->
                        progress.report(screenshot.descriptor.clientAttachmentId, transferred)
                    },
                )
            }
            progress.complete(screenshot.descriptor.clientAttachmentId)
        }

        private fun isRetryable(error: Throwable): Boolean =
            when (error) {
                is DirectStorageException -> error.statusCode in RETRYABLE_HTTP_CODES || error.statusCode >= 500
                is HttpException -> error.code() in RETRYABLE_HTTP_CODES || error.code() >= 500
                is IOException -> true
                else -> false
            }

        private suspend fun <T> retryTransient(
            stopOnExpiredLink: Boolean = false,
            operation: suspend () -> T,
        ): T {
            var lastError: Throwable? = null
            repeat(TRANSFER_ATTEMPTS) { attempt ->
                val result = runCatching { operation() }
                if (result.isSuccess) return result.getOrThrow()
                val error = requireNotNull(result.exceptionOrNull())
                if (stopOnExpiredLink && error is StorageLinkExpiredException) return result.getOrThrow()
                if (!isRetryable(error) || attempt == TRANSFER_ATTEMPTS - 1) return result.getOrThrow()
                lastError = error
                delay((attempt + 1) * RETRY_DELAY_MILLIS)
            }
            return Result.failure<T>(lastError ?: IOException("Feedback request failed.")).getOrThrow()
        }

        companion object {
            private const val TRANSFER_ATTEMPTS = 3
            private const val RETRY_DELAY_MILLIS = 250L
            private val RETRYABLE_HTTP_CODES = setOf(408, 425, 429)
        }
    }

internal class FeedbackUploadProgressAggregator(
    prepared: List<PreparedFeedbackScreenshot>,
    private val callback: (FeedbackUploadProgress) -> Unit,
) {
    private val imageSizes =
        prepared.associate { screenshot ->
            screenshot.descriptor.clientAttachmentId to screenshot.file.length()
        }
    private val transferredByImage = imageSizes.keys.associateWith { 0L }.toMutableMap()
    private val totalBytes = imageSizes.values.sum()

    fun start() {
        if (imageSizes.isNotEmpty()) publish()
    }

    fun report(
        clientAttachmentId: String,
        bytesTransferred: Long,
    ) {
        val imageSize = imageSizes[clientAttachmentId] ?: return
        val previous = transferredByImage.getValue(clientAttachmentId)
        transferredByImage[clientAttachmentId] = bytesTransferred.coerceIn(previous, imageSize)
        publish()
    }

    fun complete(clientAttachmentId: String) {
        val imageSize = imageSizes[clientAttachmentId] ?: return
        transferredByImage[clientAttachmentId] = imageSize
        publish()
    }

    private fun publish() {
        callback(
            FeedbackUploadProgress(
                bytesTransferred = transferredByImage.values.sum(),
                totalBytes = totalBytes,
                completedImages = transferredByImage.count { (id, bytes) -> bytes >= imageSizes.getValue(id) },
                totalImages = imageSizes.size,
            ),
        )
    }
}

private fun FeedbackScreenshotConfigWire.toDomain() =
    FeedbackScreenshotConfig(
        enabled = enabled,
        available = available,
        maxImages = minOf(maxImages, 3),
        maxImageSizeBytes = maxImageSizeBytes,
        maxTotalSizeBytes = maxTotalSizeBytes,
        acceptedContentTypes = acceptedContentTypes,
    )

private fun FeedbackDraft.toSubmissionRequest(
    submissionId: String,
    screenshots: List<PreparedFeedbackScreenshot>,
) = CreateFeedbackSubmissionRequest(
    clientSubmissionId = submissionId,
    screenshots = screenshots.map(PreparedFeedbackScreenshot::descriptor),
    category = category,
    message = message,
    canContact = canContact,
    workspaceId = workspaceId,
    clientKind = clientKind,
    appVersion = appVersion,
    pageOrView = pageOrView,
    osOrBrowser = osOrBrowser,
)
