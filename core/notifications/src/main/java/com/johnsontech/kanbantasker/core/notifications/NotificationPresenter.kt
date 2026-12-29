package com.johnsontech.kanbantasker.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

internal object NotificationPresenter {
    private const val REMINDERS_CHANNEL = "kanban_reminders"
    private var displayedOwner: ReminderOwner? = null
    private var redacted = false

    @Synchronized
    fun retainOwner(
        context: Context,
        owner: ReminderOwner?,
    ) {
        if (owner == null || displayedOwner != owner) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.activeNotifications
                .filter { it.notification.channelId == REMINDERS_CHANNEL }
                .forEach { manager.cancel(it.tag, it.id) }
            redacted = false
        }
        displayedOwner = owner
    }

    @Synchronized
    fun redactForRevalidation(
        context: Context,
        owner: ReminderOwner,
    ) {
        // Only replace existing reminders for the same live session. A new process
        // has no trusted owner and must discard any previous notifications.
        if (displayedOwner != owner) return retainOwner(context, null)
        if (redacted) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications
            .filter { it.notification.channelId == REMINDERS_CHANNEL }
            .forEach { active ->
                try {
                    ReminderRedaction.replace(context, manager, active)
                } catch (_: RuntimeException) {
                    manager.cancel(active.tag, active.id)
                }
            }
        redacted = true
    }

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                REMINDERS_CHANNEL,
                "Task reminders",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = "Time-sensitive reminders for your Kanban Tasker items." },
        )
    }

    @Synchronized
    fun showReminder(
        context: Context,
        reminder: ReminderNotification,
        ownsAuthority: () -> Boolean,
    ) {
        // Serialize publication with account cleanup and recheck after any wait.
        if (!ownsAuthority()) return
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        retainOwner(context, reminder.owner)
        redacted = false
        val intent =
            Intent(Intent.ACTION_VIEW, Uri.parse(reminder.deepLink)).apply {
                setPackage(context.packageName)
                putExtra(EXTRA_REMINDER_ACCOUNT, reminder.owner.accountId)
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                reminder.stableId.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val builder =
            NotificationCompat
                .Builder(context, REMINDERS_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_kanban_tasker)
                .setColor(0xFF126DFF.toInt())
                .setContentTitle(ReminderNotificationContent.title(reminder.taskTitle))
                .setContentText(ReminderNotificationContent.BODY)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
        val notification = builder.build()
        if (ownsAuthority()) NotificationManagerCompat.from(context).notify(reminder.stableId.hashCode(), notification)
    }
}

internal object ReminderNotificationContent {
    private const val MAX_TITLE_LENGTH = 120

    // Reminders can be early, delayed during recovery or read much later.
    const val BODY = "Task reminder"

    fun title(taskTitle: String): String =
        taskTitle
            .trim()
            .take(MAX_TITLE_LENGTH)
            .ifBlank { "Kanban Tasker reminder" }
}
