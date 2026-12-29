package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import com.johnsontech.kanbantasker.feature.account.AccountAboutInfo
import com.johnsontech.kanbantasker.feature.account.WhatsNewSettings
import org.junit.Rule
import org.junit.Test

class WhatsNewInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test fun notesOpenExplicitlyScrollAtLargeTextAndDismiss() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                MaterialTheme { WhatsNewSettings(AccountAboutInfo(versionName = "0.0.1-readiness", versionCode = 4739)) }
            }
        }
        compose.onNodeWithText("Choose how much detail you see").assertDoesNotExist()
        compose.onNodeWithText("What's new").performClick()
        compose.onNodeWithText("A clearer Android experience").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Done").assertIsDisplayed().performClick()
        compose.onNodeWithText("A clearer Android experience").assertDoesNotExist()
    }
}
