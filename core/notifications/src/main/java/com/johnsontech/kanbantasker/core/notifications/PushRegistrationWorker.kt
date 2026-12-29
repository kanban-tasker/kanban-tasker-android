package com.johnsontech.kanbantasker.core.notifications

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

@HiltWorker
internal class PushRegistrationWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted parameters: WorkerParameters,
        private val coordinator: PushRegistrationCoordinator,
    ) : CoroutineWorker(appContext, parameters) {
        override suspend fun doWork(): Result =
            when (coordinator.registerCurrentToken()) {
                PushRegistrationAttempt.Succeeded,
                PushRegistrationAttempt.NotEligible,
                -> Result.success()
                PushRegistrationAttempt.RetryableFailure -> Result.retry()
            }
    }
