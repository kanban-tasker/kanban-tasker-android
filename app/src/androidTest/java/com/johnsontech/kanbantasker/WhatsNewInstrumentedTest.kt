package com.johnsontech.kanbantasker

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.feature.account.AccountAboutInfo
import com.johnsontech.kanbantasker.feature.account.UpgradeWhatsNew
import com.johnsontech.kanbantasker.feature.account.WhatsNewSettings
import com.johnsontech.kanbantasker.feature.agenda.TodayScreen
import com.johnsontech.kanbantasker.feature.agenda.TodayUiState
import com.johnsontech.kanbantasker.feature.shell.AdaptiveShell
import com.johnsontech.kanbantasker.feature.shell.TopLevelDestination
import org.junit.Rule
import org.junit.Test

class WhatsNewInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun automaticNotesFollowTheInstalledPackagesUpdateHistory() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val installation = app.packageManager.getPackageInfo(app.packageName, 0)
        val notes = app.getSharedPreferences("test_release_notes", Context.MODE_PRIVATE)
        notes.edit().clear().apply()
        val fixture = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                if (name == "release_notes") notes else super.getSharedPreferences(name, mode)
        }
        compose.setContent {
            KanbanTaskerTheme(darkTheme = true, dynamicColor = false) {
                AdaptiveShell(TopLevelDestination.TODAY, {}) {
                    TodayScreen(TodayUiState(agenda = TodayAgenda(), loading = false), {}, {}, {}, {})
                }
                CompositionLocalProvider(LocalContext provides fixture) {
                    UpgradeWhatsNew(BuildConfig.VERSION_NAME) {}
                }
            }
        }
        val action = "View source on GitHub"
        if (installation.lastUpdateTime > installation.firstInstallTime) {
            compose.waitUntil(10_000) { compose.onAllNodesWithText(action).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("Kanban Tasker is now open source").assertIsDisplayed()
            compose.waitForIdle()
            captureReleaseScreen("android-upgrade")
            compose.onNodeWithText("Done").performClick()
        }
        compose.waitUntil(10_000) { notes.contains("seen") }
        compose.onNodeWithText(action).assertDoesNotExist()
    }

    @Test fun notesOpenExplicitlyScrollAtLargeTextAndDismiss() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                MaterialTheme { WhatsNewSettings(AccountAboutInfo(versionName = "1.1.0", versionCode = 6361)) {} }
            }
        }
        compose.onNodeWithText("View source on GitHub").assertDoesNotExist()
        compose.onNodeWithText("What's new").performClick()
        compose.onNodeWithText("Explore the Android code", substring = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("View source on GitHub").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed().performClick()
        compose.onNodeWithText("View source on GitHub").assertDoesNotExist()
    }
}
