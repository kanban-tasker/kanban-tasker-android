package com.johnsontech.kanbantasker.core.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton

interface PushRegistrationScheduler {
    fun enqueue(tokenChanged: Boolean = false)

    fun cancel()
}

@Singleton
internal class WorkManagerPushRegistrationScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : PushRegistrationScheduler {
        override fun enqueue(tokenChanged: Boolean) {
            val request =
                OneTimeWorkRequestBuilder<PushRegistrationWorker>()
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, Duration.ofSeconds(30))
                    .build()
            // A running registration may already have read the previous token. Let it finish
            // before sending the new one so a slow old request cannot overwrite the rotation.
            val policy = if (tokenChanged) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, policy, request)
        }

        override fun cancel() {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }

        private companion object {
            const val WORK_NAME = "fcm-token-registration"
        }
    }
