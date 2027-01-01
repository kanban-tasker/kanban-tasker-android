package com.johnsontech.kanbantasker

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.designsystem.KanbanTaskerTheme
import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.NotificationPreferences
import com.johnsontech.kanbantasker.core.model.UserIdentity
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.feature.account.AccountAboutInfo
import com.johnsontech.kanbantasker.feature.account.AccountIdentityProvider
import com.johnsontech.kanbantasker.feature.account.AccountNavigationActions
import com.johnsontech.kanbantasker.feature.account.AccountScreen
import com.johnsontech.kanbantasker.feature.account.AccountSettingsActions
import com.johnsontech.kanbantasker.feature.account.AccountSettingsScreen
import com.johnsontech.kanbantasker.feature.account.AccountSettingsUiState
import com.johnsontech.kanbantasker.feature.account.FeedbackAction
import com.johnsontech.kanbantasker.feature.account.FeedbackScreen
import com.johnsontech.kanbantasker.feature.account.FeedbackUiState
import com.johnsontech.kanbantasker.feature.account.MoreUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import java.io.File

class AccountExperienceInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun independentLinkingFollowsProviderConfigurationWithoutBilling() {
        var linked = 0
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalCommerceVisible provides false) {
                    AccountSettingsScreen(
                        state = AccountSettingsUiState(user = user(), loading = false),
                        actions = settingsActions().copy(linkMicrosoft = { linked++ }),
                        onBack = {},
                        hostedProviders = false,
                        providers = setOf(AccountIdentityProvider.MICROSOFT),
                    )
                }
            }
        }
        val page = compose.onNode(hasScrollAction())
        page.performScrollToNode(hasText("Link Microsoft account"))
        compose.onNodeWithText("Link Microsoft account").performClick()
        compose.onAllNodesWithText("Link Google account").assertCountEquals(0)
        compose.onAllNodesWithText("Link Apple account").assertCountEquals(0)
        page.performScrollToNode(hasText("Import & integrations"))
        compose.onAllNodesWithText("Billing contact").assertCountEquals(0)
        compose.runOnIdle { assertEquals(1, linked) }
    }

    @Test
    fun moreShowsAccountContextAndGroupsDestinationsWithoutDestructiveActions() {
        compose.setContent {
            MaterialTheme {
                AccountScreen(
                    state =
                        MoreUiState(
                            user = user(),
                            selectedWorkspace = Workspace(4, "Product Workspace"),
                            loading = false,
                        ),
                    actions = navigationActions(),
                )
            }
        }

        assertHeaderGap("more-header", compose.onNodeWithTag("more-account-summary"))
        compose.onNodeWithText("Android User").assertIsDisplayed()
        compose.onAllNodesWithText("Product Workspace")[0].assertIsDisplayed()
        compose.onNodeWithText("Work").assertIsDisplayed()
        compose.onNodeWithText("Connected services").assertIsDisplayed()
        compose.onNodeWithText("Account & support").assertIsDisplayed()
        compose.onAllNodesWithText("Sign out").assertCountEquals(0)
        compose.onAllNodesWithText("Delete account").assertCountEquals(0)
        compose.onAllNodesWithText("Microsoft To Do").assertCountEquals(0)
        compose.onAllNodesWithText("Import from Microsoft To Do (Beta)").assertCountEquals(0)
    }

    @Test
    fun accountSettingsShowsIdentityBillingWorkspaceAndDangerContext() {
        compose.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    state =
                        AccountSettingsUiState(
                            user = user(),
                            identities = user().identities,
                            selectedWorkspace = Workspace(4, "Product Workspace"),
                            billingEmailDraft = "android@example.test",
                            loading = false,
                        ),
                    actions = settingsActions(),
                    onBack = {},
                    about =
                        AccountAboutInfo(
                            versionName = "1.2.3",
                            versionCode = 42,
                            environmentLabel = "development",
                        ),
                )
            }
        }

        assertHeaderGap("account-settings-header", compose.onNodeWithText("Account"))
        compose.onNodeWithText("Signed in as").assertIsDisplayed()
        compose.onNodeWithText("Sign-in methods").assertIsDisplayed()
        compose.onAllNodesWithText("Product Workspace")[0].assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Billing contact"))
        compose.onNodeWithText("Billing contact").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("About"))
        compose.onNodeWithText("About").assertIsDisplayed()
        compose.onNodeWithText("Version 1.2.3 (42)").assertIsDisplayed()
        compose.onNodeWithText("Environment: development").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Danger zone"))
        compose.onNodeWithText("Danger zone").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun aboutLinksToAndroidSourceWithoutCommerceOrConfiguredSupport() {
        val opened = mutableListOf<String>()
        val source = "https://github.com/kanban-tasker/kanban-tasker-android"
        lateinit var inputMode: InputModeManager
        compose.setContent {
            inputMode = LocalInputModeManager.current
            KanbanTaskerTheme(darkTheme = true, dynamicColor = false) {
                CompositionLocalProvider(LocalCommerceVisible provides false) {
                    AccountSettingsScreen(
                        state = AccountSettingsUiState(user = user(), loading = false),
                        actions = settingsActions().copy(openExternalUri = { opened += it }),
                        onBack = {},
                        hostedProviders = false,
                        about = AccountAboutInfo(versionName = BuildConfig.VERSION_NAME, versionCode = BuildConfig.VERSION_CODE.toLong()),
                    )
                }
            }
        }
        val page = compose.onNode(hasScrollAction())
        page.performScrollToNode(hasText("Licenses and notices"))
        compose.onNodeWithText("Source code").assertIsDisplayed()
        compose.waitForIdle()
        captureReleaseScreen("android-settings")
        compose.onNodeWithText("What's new").performClick()
        compose.onNodeWithText("View source on GitHub").assertIsDisplayed()
        compose.waitForIdle()
        captureReleaseScreen("android-whats-new")
        compose.onNodeWithText("View source on GitHub").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.runOnIdle {
            assertEquals(listOf(source), opened)
            inputMode.requestInputMode(InputMode.Keyboard)
        }
        compose.onNodeWithText("Source code").requestFocus().assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.runOnIdle { assertEquals(listOf(source, source), opened) }
    }

    @Test
    fun independentSettingsKeepFeedbackAndHideUnconfiguredDestinations() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalCommerceVisible provides false) {
                    AccountSettingsScreen(
                        state =
                            AccountSettingsUiState(
                                user = user(),
                                preferences = NotificationPreferences(),
                                loading = false,
                            ),
                        actions = settingsActions(),
                        onBack = {},
                        hostedProviders = false,
                    )
                }
            }
        }

        val page = compose.onNode(hasScrollAction())
        page.performScrollToNode(hasText("Import & integrations"))
        compose.onAllNodesWithText("Sign-in methods").assertCountEquals(0)
        compose.onAllNodesWithText("Billing contact").assertCountEquals(0)
        page.performScrollToNode(hasText("Due-date reminders"))
        compose.onNodeWithText("This build cannot receive push reminders.", substring = true).assertIsDisplayed()
        page.performScrollToNode(hasText("Send feedback"))
        compose.onAllNodesWithText("Manage billing").assertCountEquals(0)
        page.performScrollToNode(hasText("Danger zone"))
        compose.onAllNodesWithText("Privacy policy").assertCountEquals(0)
        compose.onAllNodesWithText("Support").assertCountEquals(0)
        compose.onAllNodesWithText("Review on Google Play").assertCountEquals(0)
    }

    @Test
    fun independentSettingsOpenAllThreeOfflineNoticesWithoutCommerce() {
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalCommerceVisible provides false) {
                    AccountSettingsScreen(
                        state = AccountSettingsUiState(user = user(), loading = false),
                        actions = settingsActions(),
                        onBack = {},
                        hostedProviders = false,
                    )
                }
            }
        }

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Licenses and notices"))
        compose.onNodeWithText("Licenses and notices").performClick()
        val documents =
            mapOf(
                "Project license" to "MIT License",
                "Dependency notices" to "# Third-party notices",
                "Third-party licenses" to "Third-party license and notice texts",
            )
        documents.forEach { (label, heading) ->
            compose.onNodeWithText(label).performClick()
            compose.waitUntil(timeoutMillis = 10_000) {
                compose.onAllNodesWithText(heading, substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(heading, substring = true).assertIsDisplayed()
            compose.onNodeWithText("Back").performClick()
        }
        compose.onNodeWithText("Close").performClick()
        compose.onAllNodesWithText("Project license").assertCountEquals(0)
    }

    @Test
    fun configuredDestinationsOpenOnlyTheirOwnActions() {
        val visits = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    state = AccountSettingsUiState(user = user(), loading = false),
                    actions =
                        settingsActions().copy(
                            openPrivacy = { visits += "privacy" },
                            openSupport = { visits += "support" },
                            openPlayReview = { visits += "review" },
                            openBilling = { visits += "billing" },
                        ),
                    onBack = {},
                    about = AccountAboutInfo(reviewAvailable = true),
                )
            }
        }

        val page = compose.onNode(hasScrollAction())
        listOf("Manage billing", "Privacy policy", "Support", "Review on Google Play").forEach { label ->
            page.performScrollToNode(hasText(label))
            compose.onNodeWithText(label).performClick()
        }
        compose.runOnIdle { assertEquals(listOf("billing", "privacy", "support", "review"), visits) }
    }

    @Test
    fun accountSettingsOpensExistingMicrosoftTodoImportDestinationOnce() {
        var opens = 0
        compose.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    state = AccountSettingsUiState(user = user(), loading = false),
                    actions = settingsActions().copy(openMicrosoftTodo = { opens++ }),
                    onBack = {},
                )
            }
        }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Import from Microsoft To Do (Beta)"))
        compose.onNodeWithText("Import & integrations").assertIsDisplayed()
        compose.onNodeWithText("Import from Microsoft To Do (Beta)").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun linkedProvidersStillOfferAnotherAccountFromTheSameProvider() {
        val identities =
            listOf(
                UserIdentity(1, "microsoft", "issuer", "microsoft-subject", email = "ms@example.test"),
                UserIdentity(2, "apple", "issuer", "apple-subject", email = "apple@example.test"),
            )
        compose.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    state =
                        AccountSettingsUiState(
                            user = user().copy(identities = identities),
                            identities = identities,
                            selectedWorkspace = Workspace(4, "Product Workspace"),
                            billingEmailDraft = "android@example.test",
                            loading = false,
                        ),
                    actions = settingsActions(),
                    onBack = {},
                )
            }
        }

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Link another Microsoft account"))
        compose.onNodeWithText("Link another Microsoft account").assertIsDisplayed()
        compose.onNodeWithText("Link another Apple account").assertIsDisplayed()
    }

    @Test
    fun billingEmailSelectorOpensAndSelectsAnotherVerifiedIdentity() {
        val identities =
            listOf(
                UserIdentity(
                    1,
                    "microsoft",
                    "issuer",
                    "primary-subject",
                    email = "primary@example.test",
                    emailVerified = true,
                ),
                UserIdentity(
                    2,
                    "apple",
                    "issuer",
                    "secondary-subject",
                    email = "secondary@example.test",
                    emailVerified = true,
                ),
            )
        var selectedEmail: String? = null
        compose.setContent {
            MaterialTheme {
                AccountSettingsScreen(
                    state =
                        AccountSettingsUiState(
                            user = user().copy(identities = identities),
                            identities = identities,
                            billingEmailDraft = "primary@example.test",
                            loading = false,
                        ),
                    actions = settingsActions().copy(changeBillingEmail = { selectedEmail = it }),
                    onBack = {},
                )
            }
        }

        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag("billing-email-selector"))
        compose.onNodeWithTag("billing-email-selector").performClick()
        compose.onNodeWithTag("billing-email-option:secondary@example.test").performClick()

        compose.runOnIdle { assertEquals("secondary@example.test", selectedEmail) }
    }

    @Test
    fun feedbackCategoriesUseCustomerFacingLabels() {
        compose.setContent {
            MaterialTheme {
                FeedbackScreen(
                    state = FeedbackUiState(loadingConfig = false),
                    onBack = {},
                    onViewPlans = {},
                    onAction = {},
                )
            }
        }

        listOf("Bug", "Feature Request", "Billing / Account", "Question / Help", "Other").forEach { label ->
            compose.onNodeWithText(label).assertIsDisplayed()
        }
    }

    @Test
    fun feedbackWithoutBillingKeepsAccountAndHidesSubscriptionLanguage() {
        compose.setContent {
            androidx.compose.runtime.CompositionLocalProvider(
                com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible provides false,
            ) {
                MaterialTheme {
                    FeedbackScreen(
                        state = FeedbackUiState(loadingConfig = false),
                        onBack = {},
                        onViewPlans = {},
                        onAction = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Account").assertIsDisplayed()
        compose.onNodeWithText("Billing / Account").assertDoesNotExist()
    }

    @Test
    fun feedbackPlanLimitNavigatesToBillingWithoutResubmitting() {
        var billingNavigations = 0
        val actions = mutableListOf<FeedbackAction>()
        compose.setContent {
            MaterialTheme {
                FeedbackScreen(
                    state =
                        FeedbackUiState(
                            accountId = 7,
                            loadingConfig = false,
                            error = AppError.FeatureDenied("Upgrade to attach screenshots.", "attachments", "limited"),
                        ),
                    onBack = {},
                    onViewPlans = { billingNavigations += 1 },
                    onAction = actions::add,
                )
            }
        }

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("View plans"))
        compose.onNodeWithText("View plans").assertIsDisplayed().performClick()

        compose.runOnIdle {
            assertEquals(1, billingNavigations)
            assertFalse(actions.contains(FeedbackAction.Submit))
        }
    }

    private fun assertHeaderGap(
        headerTag: String,
        contentNode: SemanticsNodeInteraction,
    ) {
        val header = compose.onNodeWithTag(headerTag).fetchSemanticsNode().boundsInRoot
        val content = contentNode.fetchSemanticsNode().boundsInRoot
        assertEquals(with(compose.density) { 8.dp.toPx() }, content.top - header.bottom, 1f)
    }

    private fun user() = AuthUser(7, "Android User", "android@example.test")

    private fun navigationActions() =
        AccountNavigationActions(
            scheduler = {},
            workspaces = {},
            lists = {},
            ai = {},
            billing = {},
            settings = {},
            feedback = {},
            refresh = {},
            dismissError = {},
        )

    private fun settingsActions() =
        AccountSettingsActions(
            refreshAccount = {},
            refreshWorkspace = {},
            linkApple = {},
            linkMicrosoft = {},
            linkGoogle = {},
            unlinkIdentity = { _, _ -> },
            changeBillingEmail = {},
            saveBillingEmail = {},
            savePreferences = {},
            openBilling = {},
            openMicrosoftTodo = {},
            openFeedback = {},
            openDeleteAccount = {},
            signOut = {},
            retryOperation = {},
            dismissFeedback = {},
            openExternalUri = {},
        )
}

internal fun captureReleaseScreen(name: String) {
    if (InstrumentationRegistry.getArguments().getString("captureReleaseScreens") != "true") return
    val device = InstrumentationRegistry.getInstrumentation()
    val directory = requireNotNull(device.targetContext.getExternalFilesDir("release-screens"))
    val image = requireNotNull(device.uiAutomation.takeScreenshot())
    try {
        File(directory, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    } finally {
        image.recycle()
    }
}
