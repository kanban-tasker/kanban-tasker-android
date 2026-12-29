package com.johnsontech.kanbantasker

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.ui.AppLockedScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppLockedScreenInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun retryableLockAlwaysOffersRecoveryAndSignOut() {
        var retries = 0
        var signOuts = 0
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                AppLockedScreen(
                    reason = "Cloud access could not be validated.",
                    retryable = true,
                    onRetry = { retries += 1 },
                    onSignOut = { signOuts += 1 },
                )
            }
        }

        compose.onNodeWithText("Cloud access could not be validated.").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertIsDisplayed().performClick()
        compose.onNodeWithText("Sign out").assertIsDisplayed().performClick()

        assertEquals(1, retries)
        assertEquals(1, signOuts)
    }
}
