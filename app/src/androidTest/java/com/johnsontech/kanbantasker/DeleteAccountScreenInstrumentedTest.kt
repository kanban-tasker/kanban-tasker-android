package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.johnsontech.kanbantasker.core.designsystem.LocalCommerceVisible
import com.johnsontech.kanbantasker.core.model.AccountDeletionSummary
import com.johnsontech.kanbantasker.core.model.UserIdentity
import com.johnsontech.kanbantasker.feature.account.DeleteAccountScreen
import com.johnsontech.kanbantasker.feature.account.DeleteAccountUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class DeleteAccountScreenInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun independentWithoutAppleVerificationNeverBypassesGrantOrOffersBillingWhenDisabled() {
        val state =
            accountState().copy(
                confirmation = "DELETE",
                summary = AccountDeletionSummary(
                    canDelete = true,
                    confirmationText = "DELETE",
                    billingProvider = "google_play",
                    billingRequiresExternalSubscriptionManagement = true,
                    externalSubscriptionManagementMessage = "Hosted billing fixture",
                ),
            )
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalCommerceVisible provides false) {
                    DeleteAccountScreen(
                        state = state,
                        appleReauthorizationReady = false,
                        onLoad = {},
                        onBack = {},
                        onConfirmationChange = {},
                        onDelete = {},
                        onAppleReauthorize = null,
                        onRetry = {},
                        onViewPlans = {},
                        onOpenSubscriptionManagement = {},
                    )
                }
            }
        }
        compose.onNodeWithText("Hosted billing fixture").assertDoesNotExist()
        compose.onNodeWithText("Manage in Google Play").assertDoesNotExist()
        compose.onNodeWithText("Reauthorize with Apple").assertDoesNotExist()
        compose.onNodeWithText("requires Apple verification", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Permanently delete account").assertIsNotEnabled()
    }

    @Test
    fun linkedAppleIdentityRequiresFreshGrantBeforeDeletion() {
        var deletedWithConfirmation: String? = null
        var authorizationRequested = false
        var screenState by mutableStateOf(accountState())
        compose.setContent {
            MaterialTheme {
                DeleteAccountScreen(
                    state = screenState,
                    appleReauthorizationReady = false,
                    onLoad = {},
                    onBack = {},
                    onConfirmationChange = { screenState = screenState.copy(confirmation = it) },
                    onDelete = { deletedWithConfirmation = screenState.confirmation },
                    onAppleReauthorize = { authorizationRequested = true },
                    onRetry = {},
                    onViewPlans = {},
                    onOpenSubscriptionManagement = {},
                )
            }
        }

        compose.onNode(hasSetTextAction()).performTextInput("DELETE")
        compose.onNodeWithText("Permanently delete account").assertIsNotEnabled()
        compose.onNodeWithText("Reauthorize with Apple").assertIsDisplayed().performClick()
        assertNull(deletedWithConfirmation)
        assertEquals(true, authorizationRequested)
    }

    private fun accountState() =
        DeleteAccountUiState(
            identities =
                listOf(
                    UserIdentity(
                        id = 1,
                        provider = "apple",
                        issuer = "https://appleid.apple.com",
                        subject = "apple-subject",
                    ),
                ),
            summary = AccountDeletionSummary(canDelete = true, confirmationText = "DELETE"),
            loading = false,
        )
}
