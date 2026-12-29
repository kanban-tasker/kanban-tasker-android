package com.johnsontech.kanbantasker.core.notifications

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

internal object ReminderRedaction {
    fun replace(
        context: Context,
        manager: NotificationManager,
        active: StatusBarNotification,
    ) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            manager.cancel(active.tag, active.id)
            return
        }
        // Start fresh so the old title cannot survive in extras. The immutable tap
        // still goes through normal session, workspace and task access checks.
        val replacement =
            NotificationCompat
                .Builder(context, active.notification.channelId)
                .setSmallIcon(R.drawable.ic_stat_kanban_tasker)
                .setContentTitle(ReminderNotificationContent.BODY)
                .setContentText("Open Kanban Tasker to view the task.")
                .setContentIntent(active.notification.contentIntent)
                .setWhen(active.postTime)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .build()
        manager.notify(active.tag, active.id, replacement)
    }
}
