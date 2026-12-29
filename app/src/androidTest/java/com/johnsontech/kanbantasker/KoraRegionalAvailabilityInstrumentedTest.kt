package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.AiUsageQuote
import com.johnsontech.kanbantasker.feature.ai.KoraActions
import com.johnsontech.kanbantasker.feature.ai.KoraConversationNavigation
import com.johnsontech.kanbantasker.feature.ai.KoraConversationScreen
import com.johnsontech.kanbantasker.feature.ai.KoraUiState
import org.junit.Rule
import org.junit.Test

/** Actual Compose UI with synthetic state; no account, provider or purchase access. */
class KoraRegionalAvailabilityInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun deniedRegionsPreserveDraftAndHistoryNavigationWithoutCreditPrompts() {
        val availability = mutableStateOf(AiAvailability(false, "ai_region_unsupported", "test"))
        val freePlan = mutableStateOf(false)
        compose.setContent {
            MaterialTheme {
                KoraConversationScreen(
                    state =
                        KoraUiState(
                            workspaceId = 1,
                            contextAvailable = true,
                            loading = false,
                            aiEnabled = !freePlan.value,
                            error = if (freePlan.value) AppError.FeatureDenied("Personal required", feature = "ai_assistant") else null,
                            draft = "Keep this draft",
                            regionalAvailability = availability.value,
                            usageQuote = AiUsageQuote("fixture", "fixture", "ai", "ai", 5, 0, false, 5),
                        ),
                    actions =
                        KoraActions(
                            newConversation = {},
                            send = { error("Denied UI must not send") },
                            quote = {},
                            clearQuote = {},
                            executeAction = {},
                            requestDeleteCurrent = {},
                            retry = {},
                            refresh = {},
                        ),
                    navigation = KoraConversationNavigation(back = {}, newConversation = {}),
                )
            }
        }

        for (reason in listOf("ai_region_unsupported", "ai_region_unverified", "ai_region_check_unavailable")) {
            for (free in listOf(false, true)) {
                compose.runOnIdle { freePlan.value = free }
                compose.runOnIdle { availability.value = AiAvailability(false, reason, "test") }
                compose.onNodeWithText(availability.value.message).assertIsDisplayed()
                compose.onNodeWithText("Keep this draft").assertIsDisplayed()
                compose.onNodeWithContentDescription("Send").assertIsNotEnabled()
                compose.onNodeWithContentDescription("Chat history").assertIsEnabled()
                compose.onAllNodesWithText("View credits and plans").assertCountEquals(0)
                compose.onAllNodesWithText("View plans").assertCountEquals(0)
            }
        }

        compose.runOnIdle {
            freePlan.value = false
            availability.value = AiAvailability(true, null, "test")
        }
        compose.onNodeWithText("Keep this draft").assertIsDisplayed()
        compose.onNodeWithContentDescription("Send").assertIsEnabled()
        compose.onNodeWithText("View credits and plans").assertIsDisplayed()
    }
}
