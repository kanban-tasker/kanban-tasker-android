package com.johnsontech.kanbantasker.widget

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.withTimeoutOrNull

@HiltWorker
class TodayWidgetPeriodicTriggerWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted parameters: WorkerParameters,
        private val refreshGate: TodayWidgetRefreshGate,
    ) : CoroutineWorker(appContext, parameters) {
        override suspend fun doWork(): Result {
            refreshGate.requestRefresh()
            return Result.success()
        }
    }

@HiltWorker
class TodayWidgetRefreshWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted parameters: WorkerParameters,
        private val refresher: TodayWidgetRefresher,
        private val refreshGate: TodayWidgetRefreshGate,
    ) : CoroutineWorker(appContext, parameters) {
        override suspend fun doWork(): Result {
            val refreshResult =
                refreshGate.refreshIfPlaced {
                    withTimeoutOrNull(MAX_RUNTIME_MILLIS) { refresher.refresh() } ?: TodayWidgetRefreshResult.RETRY
                }
            return when (refreshResult) {
                TodayWidgetRefreshResult.RETRY -> if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()
                else -> Result.success()
            }
        }

        private companion object {
            const val MAX_ATTEMPTS = 5
            const val MAX_RUNTIME_MILLIS = 90_000L
        }
    }

@HiltWorker
class TodayWidgetExpirationWorker
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted parameters: WorkerParameters,
        private val stateWriter: WidgetStateWriter,
        private val updater: TodayWidgetUpdater,
        private val scheduler: TodayWidgetScheduler,
    ) : CoroutineWorker(appContext, parameters) {
        override suspend fun doWork(): Result {
            when (val expiration = stateWriter.invalidateIfExpired()) {
                WidgetExpiration.Invalidated -> updater.update()
                is WidgetExpiration.Fresh -> scheduler.scheduleExpiration(expiration.deadlineMillis)
                WidgetExpiration.NotScheduled -> Unit
            }
            return Result.success()
        }
    }
