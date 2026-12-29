package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.feature.billing.BillingScreen
import com.johnsontech.kanbantasker.feature.billing.BillingUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class BillingManagementInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun openingFeedbackDisablesManagement() {
        render(opening = true)
        compose.onNodeWithText("Opening billing…").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Manage on web").assertDoesNotExist()
    }

    @Test
    fun managementErrorIsVisibleBesideTheRetryActionWithoutScrolling() {
        var attempts = 0
        render(errorMessage = "Return destination is not approved.", manage = { attempts++ })
        compose.onNodeWithText("Return destination is not approved.").assertIsDisplayed()
        compose
            .onNodeWithText("Manage on web")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, attempts)
    }

    private fun render(
        opening: Boolean = false,
        errorMessage: String? = null,
        manage: () -> Unit = {},
    ) {
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                BillingScreen(
                    state =
                        BillingUiState(
                            overview =
                                BillingOverview(
                                    status = BillingStatus("kanban_tasker", "synthetic", "personal", "active", provider = "stripe"),
                                ),
                            loading = false,
                            managementOpening = opening,
                            managementError = errorMessage,
                        ),
                    canPurchase = { false },
                    onPurchase = { error("No purchase expected") },
                    onManage = manage,
                    onRefresh = {},
                    onBack = {},
                )
            }
        }
    }
}
