package com.johnsontech.kanbantasker.core.notifications

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@AndroidEntryPoint
class KanbanFirebaseMessagingService : FirebaseMessagingService() {
    @Inject lateinit var registrationCoordinator: PushRegistrationCoordinator

    override fun onNewToken(token: String) {
        if (token.isNotBlank()) registrationCoordinator.scheduleRegistration()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val request = FcmReminderWorkRequestFactory.create(message.data, message.messageId) ?: return
        enqueueReminder(WorkManager.getInstance(this), request)
    }
}

internal fun enqueueReminder(
    workManager: WorkManager,
    request: NamedReminderWorkRequest,
) {
    workManager.enqueueUniqueWork(
        request.uniqueName,
        ExistingWorkPolicy.KEEP,
        request.workRequest,
    )
}

internal object FcmReminderWorkRequestFactory {
    fun create(
        data: Map<String, String>,
        messageId: String?,
    ): NamedReminderWorkRequest? {
        val specification = specification(data, messageId) ?: return null
        val workRequest =
            OneTimeWorkRequestBuilder<FcmReminderWorker>()
                .setInputData(specification.inputData)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setExpedited(specification.outOfQuotaPolicy)
                .build()
        return NamedReminderWorkRequest(specification.uniqueName, workRequest)
    }

    internal fun specification(
        data: Map<String, String>,
        messageId: String?,
    ): ReminderWorkRequestSpecification? {
        val reminderId = data["reminderJobId"] ?: messageId ?: return null
        return ReminderWorkRequestSpecification(
            uniqueName = "fcm-reminder-$reminderId",
            inputData =
                workDataOf(
                    FcmReminderWorker.ACCOUNT_ID to data["accountId"],
                    FcmReminderWorker.WORKSPACE_ID to data["workspaceId"],
                    FcmReminderWorker.TASK_ID to data["taskId"],
                    FcmReminderWorker.REMINDER_ID to reminderId,
                    FcmReminderWorker.EXPIRES_AT to data["expiresAt"],
                    FcmReminderWorker.ENVIRONMENT to data["environment"],
                ),
            outOfQuotaPolicy = OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST,
        )
    }
}

internal data class ReminderWorkRequestSpecification(
    val uniqueName: String,
    val inputData: Data,
    val outOfQuotaPolicy: OutOfQuotaPolicy,
)

internal data class NamedReminderWorkRequest(
    val uniqueName: String,
    val workRequest: OneTimeWorkRequest,
)
