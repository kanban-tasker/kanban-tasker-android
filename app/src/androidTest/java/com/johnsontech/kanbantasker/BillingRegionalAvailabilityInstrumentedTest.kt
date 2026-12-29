package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import com.johnsontech.kanbantasker.core.billing.PlayStoreState
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.feature.billing.BillingPurchaseProgress
import com.johnsontech.kanbantasker.feature.billing.BillingPurchaseStage
import com.johnsontech.kanbantasker.feature.billing.BillingScreen
import com.johnsontech.kanbantasker.feature.billing.BillingUiState
import org.junit.Rule
import org.junit.Test

class BillingRegionalAvailabilityInstrumentedTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun deniedRegionHidesPackUpsellAndRetainsPendingFulfillment() {
        val region = mutableStateOf(AiAvailability(false, "ai_region_unsupported", "test"))
        compose.setContent {
            MaterialTheme {
                BillingScreen(
                    state =
                        BillingUiState(
                            regionalAvailability = region.value,
                            overview =
                                BillingOverview(
                                    status =
                                        BillingStatus(
                                            productCode = "kanban_tasker",
                                            accountId = "synthetic",
                                            planCode = "free",
                                            subscriptionStatus = "none",
                                        ),
                                ),
                            loading = false,
                            playState = PlayStoreState.Ready,
                            purchaseProgress =
                                BillingPurchaseProgress(
                                    "ai_credits_500",
                                    PlayProductType.ONE_TIME,
                                    BillingPurchaseStage.CONFIRMING_ACCESS,
                                ),
                        ),
                    canPurchase = { false },
                    onPurchase = { error("Regional denial must not offer a purchase") },
                    onManage = {},
                    onRefresh = {},
                    onBack = {},
                )
            }
        }
        for (reason in listOf("ai_region_unsupported", "ai_region_unverified", "ai_region_check_unavailable")) {
            compose.runOnIdle { region.value = AiAvailability(false, reason, "test") }
            compose.onNode(hasScrollAction()).performScrollToNode(hasText(region.value.message))
            compose.onNodeWithText(region.value.message).assertIsDisplayed()
            compose.onNodeWithText("View Personal plan").assertDoesNotExist()
            compose.onNodeWithText("Buy").assertDoesNotExist()
            compose.onNode(hasScrollAction()).performScrollToNode(hasText("Updating your AI credit balance..."))
            compose.onNodeWithText("Updating your AI credit balance...").assertIsDisplayed()
        }
    }
}
