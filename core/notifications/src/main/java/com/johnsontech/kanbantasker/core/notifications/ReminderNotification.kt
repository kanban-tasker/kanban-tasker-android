package com.johnsontech.kanbantasker.core.notifications

// A restriction on a tap, never evidence that this account is signed in or has access.
const val EXTRA_REMINDER_ACCOUNT = "kanban.reminder.account"

internal data class ReminderNotification(
    val deepLink: String,
    val stableId: String,
    val taskTitle: String,
    val owner: ReminderOwner,
)

internal data class ReminderOwner(
    val accountId: Int,
    val sessionGeneration: Long,
)
