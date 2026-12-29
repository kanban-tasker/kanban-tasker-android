package com.johnsontech.kanbantasker.widget

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

interface TodayWidgetScheduler {
    fun schedulePeriodicRefresh()

    fun requestRefresh()

    fun cancelRefreshes()

    fun scheduleExpiration(deadlineMillis: Long)

    fun cancelExpiration()
}

@Singleton
class WorkManagerTodayWidgetScheduler
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : TodayWidgetScheduler {
        override fun schedulePeriodicRefresh() {
            val request =
                PeriodicWorkRequestBuilder<TodayWidgetPeriodicTriggerWorker>(
                    REFRESH_INTERVAL_MINUTES,
                    TimeUnit.MINUTES,
                ).build()
            workManager().enqueueUniquePeriodicWork(PERIODIC_REFRESH_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        override fun requestRefresh() {
            val request =
                OneTimeWorkRequestBuilder<TodayWidgetRefreshWorker>()
                    .setConstraints(networkConstraints())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, MINIMUM_BACKOFF_SECONDS, TimeUnit.SECONDS)
                    .build()
            workManager().enqueueUniqueWork(IMMEDIATE_REFRESH_WORK, ExistingWorkPolicy.KEEP, request)
        }

        override fun cancelRefreshes() {
            // Expiration must still erase any previously validated task snapshot.
            workManager().cancelUniqueWork(PERIODIC_REFRESH_WORK)
            workManager().cancelUniqueWork(IMMEDIATE_REFRESH_WORK)
        }

        override fun scheduleExpiration(deadlineMillis: Long) {
            val delayMillis = (deadlineMillis - System.currentTimeMillis()).coerceAtLeast(0)
            val request =
                OneTimeWorkRequestBuilder<TodayWidgetExpirationWorker>()
                    .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                    .build()
            workManager().enqueueUniqueWork(EXPIRATION_WORK, ExistingWorkPolicy.REPLACE, request)
        }

        override fun cancelExpiration() {
            workManager().cancelUniqueWork(EXPIRATION_WORK)
        }

        private fun workManager(): WorkManager = WorkManager.getInstance(context)

        private fun networkConstraints(): Constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        private companion object {
            const val REFRESH_INTERVAL_MINUTES = 15L
            const val MINIMUM_BACKOFF_SECONDS = 30L
            const val PERIODIC_REFRESH_WORK = "today-widget-periodic-refresh"
            const val IMMEDIATE_REFRESH_WORK = "today-widget-immediate-refresh"
            const val EXPIRATION_WORK = "today-widget-expiration"
        }
    }
