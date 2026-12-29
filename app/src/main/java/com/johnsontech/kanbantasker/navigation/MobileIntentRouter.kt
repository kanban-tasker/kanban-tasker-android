package com.johnsontech.kanbantasker.navigation

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.net.toUri
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.notifications.EXTRA_REMINDER_ACCOUNT
import com.johnsontech.kanbantasker.widget.TodayWidgetActions

internal class MobileIntentRouter(
    private val environment: EnvironmentConfig,
    private val onToday: () -> Unit,
    private val onTask: (Int, Int, Int?) -> Boolean,
    private val onLoginCode: (String) -> Unit,
    private val onCallback: (MobileCallback) -> Unit,
    private val allowCallback: (Uri) -> Boolean = { true },
) {
    private var handledLogin = false
    private var discardedTaskLaunch = false

    fun handleLaunch(
        intent: Intent?,
        savedState: Bundle?,
    ) {
        // Android can redeliver the original launch intent after rotation or process recreation.
        // Persist flags only. A new intent is always a fresh delivery.
        handledLogin = savedState?.getBoolean(HANDLED_LOGIN) == true
        discardedTaskLaunch = savedState?.getBoolean(DISCARDED_TASK_LAUNCH) == true
        route(intent, restoringLogin = handledLogin, skipTask = discardedTaskLaunch)
    }

    fun discardTaskLaunch() {
        discardedTaskLaunch = true
    }

    fun saveState(outState: Bundle) {
        if (handledLogin) outState.putBoolean(HANDLED_LOGIN, true)
        if (discardedTaskLaunch) outState.putBoolean(DISCARDED_TASK_LAUNCH, true)
    }

    fun handle(intent: Intent?) = route(intent, restoringLogin = false)

    private fun route(
        intent: Intent?,
        restoringLogin: Boolean,
        skipTask: Boolean = false,
    ) {
        TodayWidgetActions.taskTarget(intent, environment.applicationId)?.let { target ->
            if (!skipTask) discardedTaskLaunch = !onTask(target.workspaceId, target.taskId, null)
            return
        }
        if (TodayWidgetActions.isOpenToday(intent, environment.applicationId)) {
            onToday()
            return
        }
        val uri = intent?.data ?: return
        when {
            isAllowedTaskLink(uri) -> if (!skipTask) handleTaskLink(uri, intent)
            isAllowedCallback(uri) && allowCallback(uri) -> handleCallback(uri, restoringLogin)
        }
    }

    private fun handleTaskLink(
        uri: Uri,
        intent: Intent,
    ) {
        val workspaceId = uri.getQueryParameter("workspaceId")?.toIntOrNull()
        val taskId = uri.getQueryParameter("taskId")?.toIntOrNull()
        if (workspaceId == null || taskId == null) return
        val reminderAccount = if (intent.hasExtra(EXTRA_REMINDER_ACCOUNT)) intent.getIntExtra(EXTRA_REMINDER_ACCOUNT, -1) else null
        // The ViewModel owns pending taps across rotation. Never replay a reminder from saved launch state.
        discardedTaskLaunch = !onTask(workspaceId, taskId, reminderAccount) || reminderAccount != null
    }

    private fun handleCallback(
        uri: Uri,
        restoringLogin: Boolean,
    ) {
        val flow = MobileCallbackFlow.fromWireValue(uri.getQueryParameter("flow")) ?: return
        if (flow == MobileCallbackFlow.Login) {
            if (restoringLogin) return
            handledLogin = true
        }
        val callback =
            MobileCallback(
                flow = flow,
                appleGrant =
                    when (flow) {
                        MobileCallbackFlow.ReauthorizeUnlink ->
                            uri.getQueryParameter("identityReauthorizationGrant").nonBlankOrNull()
                        else -> uri.getQueryParameter("appleReauthorizationGrant").nonBlankOrNull()
                    },
                linked = uri.getQueryParameter("linked").nonBlankOrNull(),
                result = uri.getQueryParameter("result").nonBlankOrNull(),
                errorCode = callbackErrorCode(flow, uri),
            )
        if (flow == MobileCallbackFlow.Login && callback.errorCode == null) {
            val code = uri.getQueryParameter("code").nonBlankOrNull()
            if (code != null) onLoginCode(code) else onCallback(callback)
            return
        }
        onCallback(callback)
    }

    private fun callbackErrorCode(
        flow: MobileCallbackFlow,
        uri: Uri,
    ): String? =
        when (flow) {
            MobileCallbackFlow.Login -> uri.getQueryParameter("appleAuthError")
            MobileCallbackFlow.Link -> uri.getQueryParameter("appleLinkError")
            MobileCallbackFlow.ReauthorizeDelete -> uri.getQueryParameter("appleReauthorizationError")
            MobileCallbackFlow.ReauthorizeUnlink -> uri.getQueryParameter("identityReauthorizationError")
            MobileCallbackFlow.MicrosoftTodo -> uri.getQueryParameter("error")
        }.nonBlankOrNull()

    private fun isAllowedCallback(uri: Uri): Boolean {
        if (environment.name == "development") {
            return uri.scheme == "kanbantasker-debug" && uri.host == "mobile" && uri.encodedPath == "/callback"
        }
        val expected = environment.mobileCallbackUrl.toUri()
        return uri.matchesHttpsOriginAndPath(expected, "/mobile/callback")
    }

    private fun isAllowedTaskLink(uri: Uri): Boolean {
        if (environment.name == "development") return uri.scheme == "kanbantasker-debug" && uri.host == "boards"
        val expected = environment.webBaseUrl.toUri()
        return uri.matchesHttpsOriginAndPath(expected, "/boards")
    }
}

private const val HANDLED_LOGIN = "kanban.mobile.handledLogin"
private const val DISCARDED_TASK_LAUNCH = "kanban.mobile.discardedTaskLaunch"

private fun Uri.matchesHttpsOriginAndPath(
    expected: Uri,
    path: String,
): Boolean =
    scheme.equals("https", ignoreCase = true) &&
        host.equals(expected.host, ignoreCase = true) &&
        effectiveHttpsPort() == expected.effectiveHttpsPort() &&
        encodedPath == path

private fun Uri.effectiveHttpsPort(): Int = if (port == -1) 443 else port

private fun String?.nonBlankOrNull(): String? = this?.takeIf(String::isNotBlank)
