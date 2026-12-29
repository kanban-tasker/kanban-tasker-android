package com.johnsontech.kanbantasker.core.notifications

import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderNotificationContentTest {
    @Test
    fun `advance and delayed notifications never claim the task is due now`() {
        assertEquals("Task reminder", ReminderNotificationContent.BODY)
    }

    @Test
    fun `uses the trimmed task title`() {
        assertEquals("Prepare launch notes", ReminderNotificationContent.title("  Prepare launch notes  "))
    }

    @Test
    fun `falls back when the task title is blank`() {
        assertEquals("Kanban Tasker reminder", ReminderNotificationContent.title("   "))
    }

    @Test
    fun `bounds the notification title length`() {
        assertEquals(120, ReminderNotificationContent.title("a".repeat(160)).length)
    }
}
