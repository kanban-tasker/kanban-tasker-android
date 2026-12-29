package com.johnsontech.kanbantasker.core.notifications

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.time.Clock

@HiltWorker
class FcmReminderWorker
    @Suppress("LongParameterList")
    @AssistedInject
    constructor(
        @Assisted appContext: Context,
        @Assisted parameters: WorkerParameters,
        private val sessionRepository: SessionRepository,
        private val accessRepository: AccessRepository,
        private val api: KanbanApiService,
        private val environment: EnvironmentConfig,
        private val clock: Clock,
    ) : CoroutineWorker(appContext, parameters) {
        override suspend fun doWork(): Result {
            val reminder = reminderRequest() ?: return Result.success()
            val generation = sessionRepository.generation
            val cooldown =
                ReminderRetryCooldown(
                    applicationContext.getSharedPreferences(ReminderRetryCooldown.PREFERENCES, Context.MODE_PRIVATE),
                    clock,
                )
            if (!ReminderDeliveryPolicy.canAttempt(runAttemptCount) ||
                !ReminderDeliveryPolicy.isEnvelopeEligible(reminder, environment.name, clock.millis())
            ) {
                cooldown.clear(id.toString())
                return Result.success()
            }
            if (!cooldown.awaitReady(id.toString(), reminder.expiresAt)) return Result.retry()
            val coordinator = ReminderDeliveryCoordinator(sessionRepository, accessRepository, api, environment.name, clock)
            val outcome =
                coordinator.deliver(reminder, runAttemptCount, generation) { task, ownsAuthority ->
                    NotificationPresenter.showReminder(
                        applicationContext,
                        ReminderNotification(
                            deepLink(reminder.workspaceId, reminder.taskId),
                            reminder.reminderId,
                            task.title,
                            ReminderOwner(reminder.accountId, generation),
                        ),
                        ownsAuthority,
                    )
                }
            return when (outcome) {
                ReminderDeliveryOutcome.Complete -> {
                    cooldown.clear(id.toString())
                    Result.success()
                }
                ReminderDeliveryOutcome.Retry -> Result.retry()
                is ReminderDeliveryOutcome.RateLimited -> {
                    if (cooldown.record(id.toString(), outcome.retryAfterMillis, reminder.expiresAt)) Result.retry() else Result.failure()
                }
            }
        }

        private fun reminderRequest(): ReminderRequest? =
            ReminderDeliveryPolicy.parse(
                RawReminderRequest(
                    accountId = inputData.getString(ACCOUNT_ID),
                    workspaceId = inputData.getString(WORKSPACE_ID),
                    taskId = inputData.getString(TASK_ID),
                    reminderId = inputData.getString(REMINDER_ID),
                    expiresAt = inputData.getString(EXPIRES_AT),
                    environment = inputData.getString(ENVIRONMENT),
                ),
            )

        private fun deepLink(
            workspaceId: Int,
            taskId: Int,
        ): String =
            if (environment.name == "development") {
                "kanbantasker-debug://boards?workspaceId=$workspaceId&taskId=$taskId"
            } else {
                "${environment.webBaseUrl.trimEnd('/')}/boards?workspaceId=$workspaceId&taskId=$taskId"
            }

        companion object {
            const val ACCOUNT_ID = "account_id"
            const val WORKSPACE_ID = "workspace_id"
            const val TASK_ID = "task_id"
            const val REMINDER_ID = "reminder_id"
            const val EXPIRES_AT = "expires_at"
            const val ENVIRONMENT = "environment"
        }
    }
