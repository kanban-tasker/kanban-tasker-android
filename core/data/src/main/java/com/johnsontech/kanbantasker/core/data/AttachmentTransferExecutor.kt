package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AttachmentTransferPhase
import com.johnsontech.kanbantasker.core.model.DownloadedAttachment
import com.johnsontech.kanbantasker.core.network.AttachmentUploadSessionWire
import com.johnsontech.kanbantasker.core.network.CompleteAttachmentUploadRequest
import com.johnsontech.kanbantasker.core.network.CreateAttachmentUploadRequest
import com.johnsontech.kanbantasker.core.network.DirectStorageClient
import com.johnsontech.kanbantasker.core.network.DirectStorageException
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.StorageLinkExpiredException
import com.johnsontech.kanbantasker.core.network.StorageUploadRequest
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AttachmentTransferExecutor
    @Inject
    constructor(
        private val environment: EnvironmentConfig,
        private val access: AccessRepository,
        private val support: RepositorySupport,
        private val api: KanbanApiService,
        private val storage: DirectStorageClient,
        private val store: AttachmentTransferStore,
    ) {
        suspend fun failPermanently(
            clientUploadId: String,
            message: String,
        ) {
            store.find(clientUploadId)?.let { job ->
                store.update(job.copy(phase = AttachmentTransferPhase.FAILED, message = message))
            }
        }

        suspend fun execute(
            clientUploadId: String,
            onProgress: (Long, Long) -> Unit,
        ): AttachmentExecutionResult {
            val job = store.find(clientUploadId) ?: return AttachmentExecutionResult.Failure("Upload not found.")
            val ownershipError =
                AttachmentTransferPolicy.validateOwnership(
                    job = job,
                    environment = environment.name,
                    currentAccountId = support.currentUser()?.id,
                    accessGranted = access.state.value is AccessState.Granted,
                )
            if (ownershipError != null) return ownershipError
            return runCatching {
                support.withOwnedRequest(job.accountId) { executeOwned(job, onProgress) }
            }.fold(
                onSuccess = { AttachmentExecutionResult.Success },
                onFailure = { error ->
                    if (error is CancellationException) throw error
                    handleFailure(job, error)
                },
            )
        }

        suspend fun download(
            workspaceId: Int,
            taskId: Int,
            attachmentId: Int,
            onProgress: (Long, Long) -> Unit = { _, _ -> },
        ): DownloadedAttachment {
            var lastError: Throwable? = null
            repeat(DIRECT_STORAGE_ATTEMPTS) {
                val result = runCatching { downloadOnce(workspaceId, taskId, attachmentId, onProgress) }
                result.getOrNull()?.let { return it }
                val error = requireNotNull(result.exceptionOrNull())
                if (error !is StorageLinkExpiredException) throw error
                lastError = error
            }
            throw lastError ?: IOException("The attachment download link expired.")
        }

        private suspend fun downloadOnce(
            workspaceId: Int,
            taskId: Int,
            attachmentId: Int,
            onProgress: (Long, Long) -> Unit,
        ): DownloadedAttachment {
            val link = api.attachmentDownloadLink(workspaceId, taskId, attachmentId)
            val destination = store.downloadDestination(attachmentId, link.fileName)
            // Cancellation can release the caller before OkHttp finishes cleaning up.
            // Each attempt owns its path, including retries for the same attachment.
            val temporary = File.createTempFile("download-", ".part", destination.parentFile)
            val result =
                runCatching {
                    storage.download(link.downloadUrl, temporary, link.sizeBytes, onProgress)
                    check(temporary.length() == link.sizeBytes) { "Downloaded attachment size did not match." }
                    AttachmentTransferPolicy.replaceFile(temporary, destination)
                    DownloadedAttachment(
                        localPath = destination.absolutePath,
                        fileName = link.fileName,
                        contentType = link.contentType,
                        sizeBytes = link.sizeBytes,
                    )
                }
            if (result.isFailure) temporary.delete()
            return result.getOrThrow()
        }

        private suspend fun executeOwned(
            initialJob: AttachmentTransferJob,
            onProgress: (Long, Long) -> Unit,
        ) {
            val stagedFile = store.stagedFile(initialJob)
            check(stagedFile.isFile && stagedFile.length() == initialJob.sizeBytes) {
                "The staged upload file is missing or changed."
            }
            var job = initialJob.copy(phase = AttachmentTransferPhase.UPLOADING, message = null)
            store.update(job)
            var session = startUpload(job)
            job = updateAttachmentIdentity(job, session)
            if (session.uploadUrl.isBlank()) {
                completeLocally(job)
                return
            }
            session = replaceExpiredSession(job, session)
            job = updateAttachmentIdentity(job, session)
            val (completedJob, eTag) = uploadWithFreshLink(job, session, stagedFile, onProgress)
            api.completeAttachmentUpload(
                completedJob.workspaceId,
                completedJob.taskId,
                requireNotNull(completedJob.attachmentId),
                CompleteAttachmentUploadRequest(completedJob.sha256, eTag, completedJob.sizeBytes),
            )
            completeLocally(completedJob)
        }

        private suspend fun uploadWithFreshLink(
            job: AttachmentTransferJob,
            initialSession: AttachmentUploadSessionWire,
            stagedFile: File,
            onProgress: (Long, Long) -> Unit,
        ): Pair<AttachmentTransferJob, String?> =
            try {
                job to upload(job, initialSession, stagedFile, onProgress)
            } catch (_: StorageLinkExpiredException) {
                cancelPending(job)
                val replacement = startUpload(job.copy(attachmentId = null))
                val replacementJob = updateAttachmentIdentity(job, replacement)
                replacementJob to upload(replacementJob, replacement, stagedFile, onProgress)
            }

        private suspend fun upload(
            job: AttachmentTransferJob,
            session: AttachmentUploadSessionWire,
            file: File,
            onProgress: (Long, Long) -> Unit,
        ): String? {
            check(job.sizeBytes <= session.maxFileSizeBytes) {
                "The selected attachment exceeds the server upload limit."
            }
            val progress =
                TransferProgressReporter(job.sizeBytes) { sent, total ->
                    store.reportProgress(job.clientUploadId, sent)
                    onProgress(sent, total)
                }
            return storage.upload(
                request =
                    StorageUploadRequest(
                        file = file,
                        uploadUrl = session.uploadUrl,
                        requiredHeaders = session.requiredHeaders,
                        transferMode = session.transferMode,
                        blockSizeBytes = session.blockSizeBytes,
                        blockConcurrency = session.blockUploadConcurrency,
                    ),
                onProgress = { sent, _ -> progress.report(sent) },
            )
        }

        private suspend fun replaceExpiredSession(
            job: AttachmentTransferJob,
            session: AttachmentUploadSessionWire,
        ): AttachmentUploadSessionWire {
            if (session.expiresAt.value > Instant.now()) return session
            cancelPending(job)
            return startUpload(job.copy(attachmentId = null))
        }

        private suspend fun startUpload(job: AttachmentTransferJob): AttachmentUploadSessionWire =
            api.createAttachmentUpload(
                job.workspaceId,
                job.taskId,
                CreateAttachmentUploadRequest(
                    fileName = job.fileName,
                    contentType = job.contentType,
                    sizeBytes = job.sizeBytes,
                    sha256 = job.sha256,
                    clientUploadId = job.clientUploadId,
                ),
            )

        private suspend fun cancelPending(job: AttachmentTransferJob) {
            job.attachmentId?.let { attachmentId ->
                runCatching { api.cancelAttachmentUpload(job.workspaceId, job.taskId, attachmentId) }
            }
        }

        private suspend fun updateAttachmentIdentity(
            job: AttachmentTransferJob,
            session: AttachmentUploadSessionWire,
        ): AttachmentTransferJob {
            val updated = job.copy(attachmentId = session.attachment.id)
            store.update(updated)
            return updated
        }

        private suspend fun completeLocally(job: AttachmentTransferJob) {
            store.finish(
                job.copy(
                    phase = AttachmentTransferPhase.COMPLETED,
                    bytesTransferred = job.sizeBytes,
                    message = null,
                ),
            )
        }

        private suspend fun handleFailure(
            job: AttachmentTransferJob,
            error: Throwable,
        ): AttachmentExecutionResult {
            val retryable = AttachmentTransferPolicy.isRetryable(error)
            val message = if (retryable) "Upload paused and will retry." else AttachmentTransferPolicy.safeMessage(error)
            store.update(
                job.copy(
                    phase = if (retryable) AttachmentTransferPhase.QUEUED else AttachmentTransferPhase.FAILED,
                    message = message,
                ),
            )
            return if (retryable) {
                AttachmentExecutionResult.Retry(message)
            } else {
                AttachmentExecutionResult.Failure(message)
            }
        }

        companion object {
            private const val DIRECT_STORAGE_ATTEMPTS = 2
        }
    }

private object AttachmentTransferPolicy {
    private val retryableHttpCodes = setOf(408, 425, 429)

    fun validateOwnership(
        job: AttachmentTransferJob,
        environment: String,
        currentAccountId: Int?,
        accessGranted: Boolean,
    ): AttachmentExecutionResult? =
        when {
            currentAccountId == null -> AttachmentExecutionResult.Retry("Sign in to resume the upload.")
            job.environment != environment || job.accountId != currentAccountId ->
                AttachmentExecutionResult.Failure("Upload belongs to a different account or environment.")
            !accessGranted ->
                AttachmentExecutionResult.Retry("Cloud access must be validated before resuming the upload.")
            else -> null
        }

    fun isRetryable(error: Throwable): Boolean =
        when (error) {
            is DirectStorageException -> error.statusCode in retryableHttpCodes || error.statusCode >= 500
            is IOException -> true
            is HttpException -> error.code() in retryableHttpCodes || error.code() >= 500
            else -> false
        }

    fun safeMessage(error: Throwable): String =
        when (error) {
            is HttpException -> "Attachment upload was rejected (${error.code()})."
            is IllegalStateException -> error.message ?: "Attachment upload could not be completed."
            else -> "Attachment upload could not be completed."
        }

    fun replaceFile(
        source: File,
        destination: File,
    ) {
        if (destination.exists()) destination.delete()
        check(source.renameTo(destination)) { "Downloaded attachment could not be finalized." }
    }
}

internal class TransferProgressReporter(
    private val totalBytes: Long,
    private val onProgress: (Long, Long) -> Unit,
) {
    private val lastReported = AtomicLong(0)

    fun report(transferred: Long) {
        val previous = lastReported.get()
        val shouldReport = transferred >= totalBytes || transferred - previous >= PROGRESS_INTERVAL_BYTES
        if (shouldReport && lastReported.compareAndSet(previous, transferred)) {
            onProgress(transferred, totalBytes)
        }
    }

    companion object {
        private const val PROGRESS_INTERVAL_BYTES = 256L * 1024
    }
}

sealed interface AttachmentExecutionResult {
    data object Success : AttachmentExecutionResult

    data class Retry(
        val message: String,
    ) : AttachmentExecutionResult

    data class Failure(
        val message: String,
    ) : AttachmentExecutionResult
}
