package com.johnsontech.kanbantasker.work.attachment

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.johnsontech.kanbantasker.MainActivity
import com.johnsontech.kanbantasker.core.data.AttachmentExecutionResult
import com.johnsontech.kanbantasker.core.data.AttachmentReadinessResult
import com.johnsontech.kanbantasker.core.data.AttachmentTransferExecutor
import com.johnsontech.kanbantasker.core.data.AttachmentTransferJob
import com.johnsontech.kanbantasker.core.data.AttachmentTransferStore
import com.johnsontech.kanbantasker.core.data.AttachmentUploadReadiness
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
class AttachmentUploadWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted parameters: WorkerParameters,
        private val executor: AttachmentTransferExecutor,
        private val transferStore: AttachmentTransferStore,
        private val readiness: AttachmentUploadReadiness,
    ) : CoroutineWorker(appContext, parameters) {
        override suspend fun doWork(): Result {
            val clientUploadId = inputData.getString(CLIENT_UPLOAD_ID) ?: return Result.failure()
            val transfer = transferStore.find(clientUploadId) ?: return Result.success()
            prepareForUpload(clientUploadId, transfer)?.let { return it }
            setForeground(createForegroundInfo(clientUploadId))
            return when (
                val outcome =
                    executor.execute(clientUploadId) { transferred, total ->
                        setProgressAsync(workDataOf(BYTES_TRANSFERRED to transferred, TOTAL_BYTES to total))
                    }
            ) {
                AttachmentExecutionResult.Success -> Result.success()
                is AttachmentExecutionResult.Failure ->
                    Result.failure(
                        workDataOf(ERROR_MESSAGE to outcome.message),
                    )
                is AttachmentExecutionResult.Retry -> retryOrFail(clientUploadId, outcome.message)
            }
        }

        private suspend fun prepareForUpload(
            clientUploadId: String,
            transfer: AttachmentTransferJob,
        ): Result? =
            when (val authority = readiness.prepare(transfer)) {
                AttachmentReadinessResult.Ready -> null
                is AttachmentReadinessResult.Retry -> retryOrFail(clientUploadId, authority.message)
                is AttachmentReadinessResult.Reject -> {
                    executor.failPermanently(clientUploadId, authority.message)
                    Result.failure(workDataOf(ERROR_MESSAGE to authority.message))
                }
            }

        private suspend fun retryOrFail(
            clientUploadId: String,
            message: String,
        ): Result {
            if (runAttemptCount < MAX_RETRY_ATTEMPTS) return Result.retry()
            executor.failPermanently(clientUploadId, "Upload could not be completed after multiple retries.")
            return Result.failure(workDataOf(ERROR_MESSAGE to message))
        }

        private fun createForegroundInfo(clientUploadId: String): ForegroundInfo {
            ensureChannel()
            val notificationId = notificationId(clientUploadId)
            val launchIntent = Intent(applicationContext, MainActivity::class.java)
            val pendingIntent =
                PendingIntent.getActivity(
                    applicationContext,
                    notificationId,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            val notification =
                NotificationCompat
                    .Builder(applicationContext, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.stat_sys_upload)
                    .setContentTitle("Uploading attachment")
                    .setContentText("Kanban Tasker is securely uploading your file.")
                    .setContentIntent(pendingIntent)
                    .setOngoing(true)
                    .setProgress(0, 0, true)
                    .build()
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                ForegroundInfo(notificationId, notification)
            }
        }

        private fun ensureChannel() {
            val manager = applicationContext.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Attachment uploads",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }

        companion object {
            const val CLIENT_UPLOAD_ID = "client_upload_id"
            const val BYTES_TRANSFERRED = "bytes_transferred"
            const val TOTAL_BYTES = "total_bytes"
            const val ERROR_MESSAGE = "error_message"
            private const val MAX_RETRY_ATTEMPTS = 5
            private const val CHANNEL_ID = "attachment_uploads"
            private const val NOTIFICATION_ID_BASE = 4_021
            private const val NOTIFICATION_ID_RANGE = 10_000

            private fun notificationId(clientUploadId: String): Int =
                NOTIFICATION_ID_BASE + (clientUploadId.hashCode() and Int.MAX_VALUE) % NOTIFICATION_ID_RANGE
        }
    }
