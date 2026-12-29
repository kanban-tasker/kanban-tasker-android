package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.johnsontech.kanbantasker.core.billing.PlayStoreState
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraUiState
import com.johnsontech.kanbantasker.feature.billing.BillingScreen
import com.johnsontech.kanbantasker.feature.billing.BillingUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SecondaryDestinationBackButtonInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun billingBackButtonIsVisibleAndInvokesNavigation() {
        var backInvocations = 0
        compose.setContent {
            MaterialTheme {
                BillingScreen(
                    state = BillingUiState(playState = PlayStoreState.Disabled, loading = false),
                    canPurchase = { false },
                    onPurchase = {},
                    onManage = {},
                    onRefresh = {},
                    onBack = { backInvocations += 1 },
                )
            }
        }

        compose.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()

        compose.runOnIdle { assertEquals(1, backInvocations) }
    }

    @Test
    fun koraBackButtonIsVisibleAndInvokesNavigation() {
        var backInvocations = 0
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state = KoraUiState(loading = false),
                    actions = koraActions(),
                    navigation = KoraConversationNavigation(back = { backInvocations += 1 }, newConversation = {}),
                )
            }
        }

        compose.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()

        compose.runOnIdle { assertEquals(1, backInvocations) }
    }

    private fun koraActions() =
        KoraActions(
            newConversation = {},
            send = {},
            quote = {},
            clearQuote = {},
            executeAction = {},
            requestDeleteCurrent = {},
            retry = {},
            refresh = {},
        )
}
