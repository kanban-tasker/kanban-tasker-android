package com.johnsontech.kanbantasker.widget

import android.content.Context
import android.content.Intent
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity

object TodayWidgetActions {
    fun openTodayIntent(context: Context): Intent =
        Intent(openTodayAction(context.packageName))
            .setClassName(context.packageName, MAIN_ACTIVITY_CLASS)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun refreshIntent(context: Context): Intent =
        Intent(refreshAction(context.packageName))
            .setPackage(context.packageName)

    fun openTaskIntent(
        context: Context,
        identity: QualifiedTaskIdentity,
    ): Intent =
        Intent(openTaskAction(context.packageName))
            .setClassName(context.packageName, MAIN_ACTIVITY_CLASS)
            .putExtra(EXTRA_WORKSPACE_ID, identity.workspaceId)
            .putExtra(EXTRA_BOARD_ID, identity.boardId)
            .putExtra(EXTRA_TASK_ID, identity.taskId)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    fun isOpenToday(
        intent: Intent?,
        applicationId: String,
    ): Boolean = intent?.action == openTodayAction(applicationId)

    fun isRefresh(
        intent: Intent?,
        applicationId: String,
    ): Boolean = intent?.action == refreshAction(applicationId)

    fun openTodayAction(applicationId: String): String = "$applicationId.widget.action.OPEN_TODAY"

    fun taskTarget(
        intent: Intent?,
        applicationId: String,
    ): QualifiedTaskIdentity? {
        if (intent?.action != openTaskAction(applicationId)) return null
        val workspaceId = intent.getIntExtra(EXTRA_WORKSPACE_ID, 0)
        val boardId = intent.getIntExtra(EXTRA_BOARD_ID, 0)
        val taskId = intent.getIntExtra(EXTRA_TASK_ID, 0)
        return if (workspaceId > 0 && boardId > 0 && taskId > 0) {
            QualifiedTaskIdentity(workspaceId, boardId, taskId)
        } else {
            null
        }
    }

    fun refreshAction(applicationId: String): String = "$applicationId.widget.action.REFRESH"

    private fun openTaskAction(applicationId: String): String = "$applicationId.widget.action.OPEN_TASK"

    private const val MAIN_ACTIVITY_CLASS = "com.johnsontech.kanbantasker.MainActivity"
    private const val EXTRA_WORKSPACE_ID = "widget.workspace_id"
    private const val EXTRA_BOARD_ID = "widget.board_id"
    private const val EXTRA_TASK_ID = "widget.task_id"
}
