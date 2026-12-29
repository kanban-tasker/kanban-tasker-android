package com.johnsontech.kanbantasker.core.notifications

import android.app.NotificationManager
import android.content.Context
import android.service.notification.StatusBarNotification
import io.mockk.clearMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.junit.Test

class NotificationPrivacyTest {
    private val manager = mockk<NotificationManager>(relaxed = true)
    private val context =
        mockk<Context> {
            every { getSystemService(NotificationManager::class.java) } returns manager
        }

    private fun notification(
        id: Int,
        channel: String,
    ): StatusBarNotification =
        mockk {
            every { this@mockk.id } returns id
            every { tag } returns null
            every { notification } returns
                mockk {
                    every { channelId } returns channel
                }
        }

    @Test
    fun `sign out removes reminders but preserves unrelated foreground notifications`() {
        every { manager.activeNotifications } returns
            arrayOf(
                notification(11, "kanban_reminders"),
                notification(12, "attachment_uploads"),
            )
        NotificationPresenter.retainOwner(context, null)
        verify(exactly = 1) { manager.cancel(null, 11) }
        verify(exactly = 0) { manager.cancel(null, 12) }
        verify(exactly = 0) { manager.cancelAll() }
    }

    @Test
    fun `account replacement clears reminders while same owner refresh preserves them`() {
        every { manager.activeNotifications } returns arrayOf(notification(11, "kanban_reminders"))
        NotificationPresenter.retainOwner(context, null)
        NotificationPresenter.retainOwner(context, ReminderOwner(101, 1))
        clearMocks(manager, answers = false)
        NotificationPresenter.retainOwner(context, ReminderOwner(101, 1))
        verify(exactly = 0) { manager.cancel(any(), any()) }
        NotificationPresenter.retainOwner(context, ReminderOwner(202, 1))
        verify(exactly = 1) { manager.cancel(null, 11) }
    }

    @Test
    fun `offline revalidation hides titles once and session replacement removes the generic reminder`() {
        val reminder = notification(11, "kanban_reminders")
        val owner = ReminderOwner(101, 8)
        every { manager.activeNotifications } returns arrayOf(reminder, notification(12, "attachment_uploads"))
        NotificationPresenter.retainOwner(context, owner)
        clearMocks(manager, answers = false)
        mockkObject(ReminderRedaction)
        try {
            every { ReminderRedaction.replace(any(), any(), any()) } returns Unit
            repeat(2) { NotificationPresenter.redactForRevalidation(context, owner) }
            verify(exactly = 1) { ReminderRedaction.replace(context, manager, reminder) }
            verify(exactly = 1) { ReminderRedaction.replace(any(), any(), any()) }
            verify(exactly = 0) { manager.cancel(any(), any()) }
            NotificationPresenter.redactForRevalidation(context, owner.copy(sessionGeneration = 9))
            verify(exactly = 1) { manager.cancel(null, 11) }
            verify(exactly = 0) { manager.cancel(null, 12) }
        } finally {
            unmockkObject(ReminderRedaction)
        }
    }

    @Test
    fun `when a private title cannot be redacted the reminder is removed`() {
        val owner = ReminderOwner(101, 13)
        every { manager.activeNotifications } returns arrayOf(notification(11, "kanban_reminders"))
        NotificationPresenter.retainOwner(context, owner)
        clearMocks(manager, answers = false)
        mockkObject(ReminderRedaction)
        try {
            every { ReminderRedaction.replace(any(), any(), any()) } throws SecurityException()
            NotificationPresenter.redactForRevalidation(context, owner)
            verify(exactly = 1) { manager.cancel(null, 11) }
        } finally {
            unmockkObject(ReminderRedaction)
        }
    }

    @Test
    fun `obsolete delivery cannot publish after authority is lost`() {
        val reminder = ReminderNotification("kanbantasker-debug://boards", "id", "Private title", ReminderOwner(101, 1))
        NotificationPresenter.showReminder(context, reminder) { false }
        verify(exactly = 0) { context.getSystemService(NotificationManager::class.java) }
    }
}
