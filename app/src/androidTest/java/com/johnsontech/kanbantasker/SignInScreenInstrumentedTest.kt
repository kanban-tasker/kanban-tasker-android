package com.johnsontech.kanbantasker

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.johnsontech.kanbantasker.core.designsystem.KANBAN_TASKER_LOGO_TEST_TAG
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.feature.auth.AuthProviderActions
import com.johnsontech.kanbantasker.feature.auth.AuthUiState
import com.johnsontech.kanbantasker.feature.auth.SignInScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SignInScreenInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun independentGoogleKeepsHostedProvidersAndOidcOff() {
        var clicks = 0
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                SignInScreen(
                    state = AuthUiState(),
                    googleSignInEnabled = true,
                    microsoftEnabled = false,
                    appleEnabled = false,
                    independent = true,
                    actions = AuthProviderActions({}, {}, { clicks++ }),
                )
            }
        }
        compose.onNodeWithText("Sign in to your own server.").assertIsDisplayed()
        compose.onNodeWithText("Continue with Microsoft").assertDoesNotExist()
        compose.onNodeWithText("Continue with Apple").assertDoesNotExist()
        compose.onNodeWithText("Continue with single sign-on").assertDoesNotExist()
        compose.onNodeWithContentDescription("Sign in with Google").performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test
    fun independentOidcIgnoresAllProviderActions() {
        var clicks = 0
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                SignInScreen(
                    state = AuthUiState(),
                    googleSignInEnabled = true,
                    actions = AuthProviderActions({}, {}, {}),
                    onServerSignIn = { clicks++ },
                )
            }
        }
        compose.onNodeWithText("Continue with Microsoft").assertDoesNotExist()
        compose.onNodeWithText("Continue with Apple").assertDoesNotExist()
        compose.onNodeWithContentDescription("Sign in with Google").assertDoesNotExist()
        compose.onNodeWithText("Continue with single sign-on").performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }

    @Test
    fun unverifiedAppleOnlyInstallHasInstructionsAndNoBrowserLaunch() {
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                SignInScreen(
                    state = AuthUiState(),
                    googleSignInEnabled = false,
                    microsoftEnabled = false,
                    appleEnabled = false,
                    independent = true,
                    actions = AuthProviderActions({}, {}, {}),
                )
            }
        }
        compose.onNodeWithText("Continue with Apple").assertDoesNotExist()
        compose.onNodeWithText("a verified link", substring = true).assertIsDisplayed()
    }

    @Test
    fun supportedProvidersAreVisibleAndActionable() {
        var microsoftClicks = 0
        var appleClicks = 0
        var googleClicks = 0
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                SignInScreen(
                    state = AuthUiState(),
                    googleSignInEnabled = true,
                    actions =
                        AuthProviderActions(
                            onMicrosoftSignIn = { microsoftClicks += 1 },
                            onAppleSignIn = { appleClicks += 1 },
                            onGoogleSignIn = { googleClicks += 1 },
                        ),
                )
            }
        }

        compose.onNodeWithTag(KANBAN_TASKER_LOGO_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithText("Google Play purchases use", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Continue with Microsoft").assertIsEnabled().performClick()
        compose.onNodeWithText("Continue with Apple").assertIsEnabled().performClick()
        compose.onNodeWithContentDescription("Sign in with Google").assertIsEnabled().performClick()

        compose.runOnIdle {
            assertEquals(1, microsoftClicks)
            assertEquals(1, appleClicks)
            assertEquals(1, googleClicks)
        }
    }

    @Test
    fun providerActionsAreDisabledDuringExchange() {
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                SignInScreen(
                    state = AuthUiState(loading = true),
                    googleSignInEnabled = true,
                    actions = AuthProviderActions({}, {}, {}),
                )
            }
        }

        compose.onNodeWithText("Continue with Microsoft").assertIsNotEnabled()
        compose.onNodeWithText("Continue with Apple").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Sign in with Google").assertIsNotEnabled()
    }

    @Test
    fun postDeletionNoticeRemainsVisibleAfterSignOut() {
        compose.setContent {
            KanbanTaskerTheme(dynamicColor = false) {
                SignInScreen(
                    state = AuthUiState(notice = "Remove Kanban Tasker from Sign in with Apple settings."),
                    googleSignInEnabled = false,
                    actions = AuthProviderActions({}, {}, {}),
                )
            }
        }

        compose.onNodeWithText("Remove Kanban Tasker from Sign in with Apple settings.").assertIsDisplayed()
        compose.onNodeWithText("Google Play purchases use", substring = true).assertDoesNotExist()
    }
}
