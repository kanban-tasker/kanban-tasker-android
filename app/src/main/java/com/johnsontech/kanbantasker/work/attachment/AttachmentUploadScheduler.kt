package com.johnsontech.kanbantasker.work.attachment

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import com.johnsontech.kanbantasker.core.domain.AttachmentWorkScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AttachmentUploadScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : AttachmentWorkScheduler {
        override suspend fun enqueue(clientUploadId: String) {
            val request =
                OneTimeWorkRequestBuilder<AttachmentUploadWorker>()
                    .setInputData(workDataOf(AttachmentUploadWorker.CLIENT_UPLOAD_ID to clientUploadId))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, MINIMUM_BACKOFF_SECONDS, TimeUnit.SECONDS)
                    .addTag(tag(clientUploadId))
                    .build()
            workManager().enqueueUniqueWork(workName(clientUploadId), ExistingWorkPolicy.REPLACE, request).await()
        }

        override suspend fun cancel(clientUploadId: String) {
            workManager().cancelUniqueWork(workName(clientUploadId)).await()
        }

        private fun workManager(): WorkManager = WorkManager.getInstance(context)

        companion object {
            private const val MINIMUM_BACKOFF_SECONDS = 30L

            private fun workName(clientUploadId: String) = "attachment-upload-$clientUploadId"

            private fun tag(clientUploadId: String) = "attachment-upload-tag-$clientUploadId"
        }
    }
