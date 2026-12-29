package com.johnsontech.kanbantasker.core.notifications

import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ReminderDeliveryPolicyTest {
    @Test
    fun `parse rejects malformed or incomplete payloads`() {
        assertNull(parse(raw().copy(accountId = "0")))
        assertNull(parse(raw().copy(workspaceId = "workspace")))
        assertNull(parse(raw().copy(taskId = null)))
        assertNull(parse(raw().copy(reminderId = " ")))
        assertNull(parse(raw().copy(expiresAt = "not-a-date")))
    }

    @Test
    fun `envelope rejects wrong environment and expired reminder`() {
        val reminder = requireNotNull(parse(raw().copy(environment = "staging", expiresAt = "2000")))

        assertFalse(ReminderDeliveryPolicy.isEnvelopeEligible(reminder, "production", 1000))
        assertFalse(ReminderDeliveryPolicy.isEnvelopeEligible(reminder, "staging", 2000))
        assertTrue(ReminderDeliveryPolicy.isEnvelopeEligible(reminder, "staging", 1999))
    }

    @Test
    fun `notification requires current account access and authoritative active task`() {
        val reminder = requireNotNull(parse(raw()))
        val task = task()

        assertFalse(canNotify(reminder, SessionState.SignedOut, granted(), task))
        assertFalse(canNotify(reminder, authenticated(202), granted(), task))
        assertFalse(canNotify(reminder, authenticated(101), AccessState.Denied("No access"), task))
        assertFalse(canNotify(reminder, authenticated(101), granted(), task.copy(id = 99)))
        assertFalse(canNotify(reminder, authenticated(101), granted(), task.copy(workspaceId = 99)))
        assertFalse(canNotify(reminder, authenticated(101), granted(), task.copy(isArchived = true)))
        assertFalse(
            canNotify(
                reminder,
                authenticated(101),
                granted(),
                task.copy(finishedAt = InstantValue(Instant.parse("2026-08-24T12:00:00Z"))),
            ),
        )
        assertTrue(canNotify(reminder, authenticated(101), granted(), task))
    }

    @Test
    fun `workspace scoped response may omit embedded workspace id`() {
        val reminder = requireNotNull(parse(raw()))

        assertTrue(canNotify(reminder, authenticated(101), granted(), task().copy(workspaceId = null)))
    }

    private fun canNotify(
        reminder: ReminderRequest,
        session: SessionState,
        access: AccessState,
        task: KanbanTask,
    ): Boolean = ReminderDeliveryPolicy.canNotify(reminder, session, access, task, nowMillis = 1000)

    private fun raw() =
        RawReminderRequest(
            accountId = "101",
            workspaceId = "22",
            taskId = "33",
            reminderId = "reminder-1",
            expiresAt = "2000",
            environment = "staging",
        )

    private fun parse(raw: RawReminderRequest): ReminderRequest? = ReminderDeliveryPolicy.parse(raw)

    private fun task() =
        KanbanTask(
            id = 33,
            boardId = 7,
            title = "Review launch",
            category = "Open",
            workspaceId = 22,
        )

    private fun authenticated(accountId: Int) =
        SessionState.Authenticated(AuthUser(accountId, "User $accountId", "user$accountId@example.test"))

    private fun granted(): AccessState = AccessState.Granted(BillingOverview())
}
