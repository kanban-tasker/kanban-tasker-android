package com.johnsontech.kanbantasker.core.notifications

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class FcmReminderWorkRequestFactoryTest {
    @Test fun `redelivery retains the pending worker and its cooldown and attempt budget`() {
        val manager = mockk<WorkManager>(relaxed = true)
        val data = mapOf("reminderJobId" to "reminder-7", "accountId" to "11")
        val first = requireNotNull(FcmReminderWorkRequestFactory.specification(data, "transport-1"))
        val repeated = requireNotNull(FcmReminderWorkRequestFactory.specification(data, "transport-2"))
        assertEquals(first.uniqueName, repeated.uniqueName)
        val pending = mockk<OneTimeWorkRequest>()
        val duplicate = mockk<OneTimeWorkRequest>()
        enqueueReminder(manager, NamedReminderWorkRequest(first.uniqueName, pending))
        enqueueReminder(manager, NamedReminderWorkRequest(repeated.uniqueName, duplicate))
        // KEEP leaves WorkManager's existing UUID, input and runAttemptCount untouched.
        verify(exactly = 1) { manager.enqueueUniqueWork(first.uniqueName, ExistingWorkPolicy.KEEP, pending) }
        verify(exactly = 1) { manager.enqueueUniqueWork(first.uniqueName, ExistingWorkPolicy.KEEP, duplicate) }
        verify(exactly = 0) { manager.enqueueUniqueWork(any(), ExistingWorkPolicy.REPLACE, any<OneTimeWorkRequest>()) }
        val another = requireNotNull(FcmReminderWorkRequestFactory.specification(data + ("reminderJobId" to "reminder-8"), null))
        assertNotEquals(first.uniqueName, another.uniqueName)
    }

    @Test
    fun `reminder delivery is expedited for Android idle execution`() {
        val specification =
            FcmReminderWorkRequestFactory.specification(
                data =
                    mapOf(
                        "reminderJobId" to "reminder-7",
                        "accountId" to "11",
                        "workspaceId" to "12",
                        "taskId" to "13",
                        "expiresAt" to "1700000000000",
                        "environment" to "staging",
                    ),
                messageId = "message-fallback",
            )

        assertNotNull(specification)
        assertEquals("fcm-reminder-reminder-7", specification?.uniqueName)
        assertEquals(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST, specification?.outOfQuotaPolicy)
        assertEquals(
            "13",
            specification
                ?.inputData
                ?.getString(FcmReminderWorker.TASK_ID),
        )
    }

    @Test
    fun `message without a durable identity is ignored`() {
        assertEquals(null, FcmReminderWorkRequestFactory.specification(emptyMap(), null))
    }
}
