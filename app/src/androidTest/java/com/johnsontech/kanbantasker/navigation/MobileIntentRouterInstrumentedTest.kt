package com.johnsontech.kanbantasker.navigation

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johnsontech.kanbantasker.BuildConfig
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.model.QualifiedTaskIdentity
import com.johnsontech.kanbantasker.core.notifications.EXTRA_REMINDER_ACCOUNT
import com.johnsontech.kanbantasker.widget.TodayWidgetActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MobileIntentRouterInstrumentedTest {
    @Test
    fun widgetTodayActionRoutesWithoutAWebUri() {
        var todayRequests = 0
        val router = router(onToday = { todayRequests += 1 })

        router.handle(Intent(TodayWidgetActions.openTodayAction(BuildConfig.APPLICATION_ID)))
        router.handle(Intent(TodayWidgetActions.openTodayAction("com.example.other")))

        assertEquals(1, todayRequests)
    }

    @Test
    fun widgetTaskActionCarriesQualifiedIdentityAndRoutesAuthoritatively() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val identity = QualifiedTaskIdentity(workspaceId = 7, boardId = 8, taskId = 9)
        val intent = TodayWidgetActions.openTaskIntent(context, identity)
        val tasks = mutableListOf<Pair<Int, Int>>()
        val router = router(onTask = { workspace, task, _ -> tasks.add(workspace to task) })

        router.handle(intent)

        assertEquals(identity, TodayWidgetActions.taskTarget(intent, BuildConfig.APPLICATION_ID))
        assertEquals(listOf(7 to 9), tasks)
    }

    @Test
    fun reminderTapCarriesAccountConstraintOnceAndOrdinaryLinkHasNone() {
        val accounts = mutableListOf<Int?>()
        val router = router(onTask = { _, _, account -> accounts.add(account) })
        val link = Uri.parse("https://cloud.kanbantasker.app/boards?workspaceId=22&taskId=33")
        val tap = Intent(Intent.ACTION_VIEW, link).putExtra(EXTRA_REMINDER_ACCOUNT, 7)
        router.handleLaunch(tap, null)
        router.handleLaunch(tap, Bundle().also(router::saveState))
        router.handle(Intent(Intent.ACTION_VIEW, link))
        assertEquals(listOf(7, null), accounts)
    }

    @Test
    fun productionRoutesOnlyTheExactVerifiedTaskOrigin() {
        val tasks = mutableListOf<Pair<Int, Int>>()
        val router = router(onTask = { workspace, task, _ -> tasks.add(workspace to task) })

        router.handle(Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.kanbantasker.app/boards?workspaceId=7&taskId=9")))
        router.handle(Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.kanbantasker.app.evil/boards?workspaceId=1&taskId=2")))
        router.handle(Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.kanbantasker.app:444/boards?workspaceId=3&taskId=4")))

        assertEquals(listOf(7 to 9), tasks)
    }

    @Test
    fun signOutDiscardsRestoredReminderButFreshTaskAndLoginIntentsStillRoute() {
        val tasks = mutableListOf<Pair<Int, Int>>()
        val logins = mutableListOf<String>()
        val first = Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.kanbantasker.app/boards?workspaceId=7&taskId=9"))
        val original = router(onTask = { workspace, task, _ -> tasks.add(workspace to task) })
        original.handleLaunch(first, null)
        original.discardTaskLaunch()
        val saved = Bundle().also(original::saveState)
        val rotated = router(onTask = { workspace, task, _ -> tasks.add(workspace to task) })
        rotated.handleLaunch(Intent(first), saved)
        val again = router(onTask = { workspace, task, _ -> tasks.add(workspace to task) }, onLoginCode = logins::add)
        again.handleLaunch(Intent(first), Bundle().also(rotated::saveState))
        assertEquals(listOf(7 to 9), tasks)
        again.handle(Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.kanbantasker.app/mobile/callback?flow=login&code=new")))
        assertEquals(listOf("new"), logins)
        again.handle(Intent(first))
        assertEquals(listOf(7 to 9, 7 to 9), tasks)
    }

    @Test
    fun widgetTaskRejectedDuringSignOutCannotReplayOnRotation() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val widget = TodayWidgetActions.openTaskIntent(context, QualifiedTaskIdentity(workspaceId = 7, boardId = 8, taskId = 9))
        val signingOut = router(onTask = { _, _, _ -> false })
        signingOut.handle(widget)
        val tasks = mutableListOf<Pair<Int, Int>>()
        val restored = router(onTask = { workspace, task, _ -> tasks.add(workspace to task) })
        restored.handleLaunch(Intent(widget), Bundle().also(signingOut::saveState))
        assertTrue(tasks.isEmpty())
        restored.handle(Intent(widget))
        assertEquals(listOf(7 to 9), tasks)
    }

    @Test
    fun productionRoutesOnlyTheExactMobileCallbackPath() {
        val loginCodes = mutableListOf<String>()
        val router = router(onLoginCode = loginCodes::add)

        router.handle(Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.kanbantasker.app/mobile/callback?flow=login&code=accepted")))
        router.handle(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://cloud.kanbantasker.app/mobile/callback/extra?flow=login&code=rejected")),
        )

        assertEquals(listOf("accepted"), loginCodes)
    }

    @Test
    fun loginLaunchIsConsumedAcrossRecreationAndNewDeliveriesStillWork() {
        val codes = mutableListOf<String>()
        val callback = "https://cloud.kanbantasker.app/mobile/callback?flow=login&code="
        val first = Intent(Intent.ACTION_VIEW, Uri.parse(callback + "first"))
        val original = router(onLoginCode = codes::add)
        original.handleLaunch(first, null)
        val state = Bundle().also(original::saveState)
        assertEquals(1, state.size())
        assertTrue(state.getBoolean(state.keySet().single()))
        val restored = router(onLoginCode = codes::add)
        restored.handleLaunch(Intent(first), state)
        val again = router(onLoginCode = codes::add)
        again.handleLaunch(Intent(first), Bundle().also(restored::saveState))
        assertEquals(listOf("first"), codes)
        again.handle(Intent(Intent.ACTION_VIEW, Uri.parse(callback + "next")))
        assertEquals(listOf("first", "next"), codes)
    }

    @Test
    fun newLoginAfterRecreationAndNonLoginCallbacksStillDispatch() {
        val callbacks = mutableListOf<MobileCallback>()
        val callback = "https://cloud.kanbantasker.app/mobile/callback?flow="
        val first = router(onCallback = callbacks::add)
        val missingCode = Intent(Intent.ACTION_VIEW, Uri.parse(callback + "login"))
        first.handleLaunch(missingCode, Bundle())
        val state = Bundle().also(first::saveState)
        router(onCallback = callbacks::add).handleLaunch(Intent(missingCode), state)
        router(onCallback = callbacks::add).handleLaunch(Intent(Intent.ACTION_VIEW, Uri.parse(callback + "link")), state)
        assertEquals(listOf(MobileCallbackFlow.Login, MobileCallbackFlow.Link), callbacks.map { it.flow })
    }

    @Test
    fun loginFailureRoutesAValidatedCallbackInsteadOfAOneTimeCode() {
        val loginCodes = mutableListOf<String>()
        val callbacks = mutableListOf<MobileCallback>()
        val router = router(onLoginCode = loginCodes::add, onCallback = callbacks::add)

        router.handle(
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse(
                    "https://cloud.kanbantasker.app/mobile/callback" +
                        "?flow=login&code=must-not-exchange&appleAuthError=environment_access_denied",
                ),
            ),
        )

        assertTrue(loginCodes.isEmpty())
        assertEquals(MobileCallbackFlow.Login, callbacks.single().flow)
        assertEquals("environment_access_denied", callbacks.single().errorCode)
    }

    @Test
    fun deletionReauthorizationRoutesEitherOpaqueGrantOrTypedError() {
        val callbacks = mutableListOf<MobileCallback>()
        val router = router(onCallback = callbacks::add)

        router.handle(
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse(
                    "https://cloud.kanbantasker.app/mobile/callback" +
                        "?flow=reauthorize_delete&appleReauthorizationGrant=opaque-grant",
                ),
            ),
        )
        router.handle(
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse(
                    "https://cloud.kanbantasker.app/mobile/callback" +
                        "?flow=reauthorize_delete&appleReauthorizationError=apple_deletion_reauthorization_failed",
                ),
            ),
        )

        assertEquals("opaque-grant", callbacks[0].appleGrant)
        assertEquals("apple_deletion_reauthorization_failed", callbacks[1].errorCode)
    }

    @Test
    fun unknownCallbackFlowIsRejected() {
        val callbacks = mutableListOf<MobileCallback>()
        val router = router(onCallback = callbacks::add)

        router.handle(
            Intent(
                Intent.ACTION_VIEW,
                Uri.parse("https://cloud.kanbantasker.app/mobile/callback?flow=unexpected&result=ok"),
            ),
        )

        assertTrue(callbacks.isEmpty())
    }

    @Test
    fun developmentRejectsNonKanbanSchemes() {
        val callbacks = mutableListOf<MobileCallback>()
        val router = router(environment = environment("development"), onCallback = callbacks::add)

        router.handle(Intent(Intent.ACTION_VIEW, Uri.parse("other://mobile/callback?flow=link")))

        assertTrue(callbacks.isEmpty())
    }

    private fun router(
        environment: EnvironmentConfig = environment("production"),
        onToday: () -> Unit = {},
        onTask: (Int, Int, Int?) -> Boolean = { _, _, _ -> true },
        onLoginCode: (String) -> Unit = {},
        onCallback: (MobileCallback) -> Unit = {},
    ): MobileIntentRouter = MobileIntentRouter(environment, onToday, onTask, onLoginCode, onCallback)

    private fun environment(name: String): EnvironmentConfig =
        EnvironmentConfig(
            name = name,
            apiBaseUrl = "https://api.example.test/",
            webBaseUrl = "https://cloud.kanbantasker.app",
            applicationId = BuildConfig.APPLICATION_ID,
            versionName = "test",
            playBillingEnabled = false,
        )
}
