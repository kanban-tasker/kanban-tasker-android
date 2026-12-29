package com.johnsontech.kanbantasker

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.billing.PlayStoreState
import com.johnsontech.kanbantasker.core.model.BillingEntitlements
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingPlan
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.feature.billing.BillingScreen
import com.johnsontech.kanbantasker.feature.billing.BillingUiState
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class BillingAccessPresentationInstrumentedTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun independentCatalogShowsItsOwnPlanWithoutHostedPurchases() {
        val overview =
            BillingOverview(
                plans =
                    listOf(
                        BillingPlan("free", "Community trial", billingInterval = "free"),
                        BillingPlan(
                            "studio_yearly",
                            "Studio access",
                            billingInterval = "year",
                            features = mapOf("max_boards" to JsonPrimitive(14)),
                        ),
                        BillingPlan("credits", "One-off credits", billingInterval = "one_time"),
                    ),
                status = BillingStatus("example", "fixture", "studio_yearly", "active"),
                entitlements =
                    BillingEntitlements(
                        "example",
                        "fixture",
                        "studio_yearly",
                        "active",
                        features = mapOf("max_boards" to JsonPrimitive(12)),
                    ),
                billingEnabled = true,
            )
        compose.setContent {
            MaterialTheme {
                BillingScreen(
                    state = BillingUiState(overview = overview, playState = PlayStoreState.Ready),
                    canPurchase = { error("Unexpected store offer") },
                    onPurchase = { error("Unexpected purchase") },
                    onManage = { error("Unexpected portal") },
                    onRefresh = {},
                    onBack = {},
                    independentServer = true,
                )
            }
        }
        compose.onNodeWithText("Studio access").assertIsDisplayed()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Community trial"))
        compose.onNodeWithText("Community trial").assertIsDisplayed()
        compose.onNodeWithText("One-off credits").assertDoesNotExist()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("12"))
        compose.onNodeWithText("12").assertIsDisplayed()
        compose.onNodeWithText("Free Cloud").assertDoesNotExist()
        compose.onNodeWithText("Upgrade to Personal", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Compare plans").assertDoesNotExist()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Refresh billing"))
        compose.onNodeWithText("Google Play", substring = true).assertDoesNotExist()
    }

    @Test
    fun complimentaryExpirationInDarkTheme() = verifyExpiration(dark = true, fontScale = 1f)

    @Test
    fun complimentaryExpirationInLightTheme() = verifyExpiration(dark = false, fontScale = 1f)

    @Test
    fun complimentaryExpirationWrapsAtLargerText() = verifyExpiration(dark = true, fontScale = 1.5f)

    @Test
    fun undatedComplimentaryAccessDoesNotInventRenewal() {
        render(dark = true, fontScale = 1f, expiration = null)
        compose.onNodeWithText("Complimentary access.").assertIsDisplayed()
        compose.onNodeWithText("Renews on", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Complimentary access ends", substring = true).assertDoesNotExist()
    }

    @Test
    fun authorizationBlockedSubscriptionCannotRenderAnEnabledPurchaseButton() {
        val state =
            BillingUiState(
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
                playState = PlayStoreState.Ready,
                offers =
                    listOf(
                        PlayStoreOffer(
                            productId = "personal_monthly",
                            productType = PlayProductType.SUBSCRIPTION,
                            title = "Personal",
                            description = "Personal plan",
                            formattedPrice = "\$7.99",
                            basePlanId = "monthly",
                        ),
                    ),
                playAuthorizationBlockedProductIds = setOf("personal_monthly"),
                loading = false,
            )
        compose.setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                BillingScreen(
                    state = state,
                    canPurchase = { false },
                    onPurchase = { error("A blocked subscription must not submit a purchase") },
                    onManage = {},
                    onRefresh = {},
                    onBack = {},
                )
            }
        }
        compose.waitForIdle()
        // A short viewport may not compose this lazy item until the list scrolls to it.
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Needs attention"))
        compose
            .onNodeWithText("Needs attention")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
        compose.onNodeWithText("Do not purchase again.", substring = true).performScrollTo().assertIsDisplayed()
    }

    private fun verifyExpiration(
        dark: Boolean,
        fontScale: Float,
    ) {
        val date = LocalDate.of(2027, 3, 2)
        val expiration = InstantValue(date.atStartOfDay(ZoneId.systemDefault()).toInstant())
        render(dark, fontScale, expiration)
        val label = "Complimentary access ends ${date.format(DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.getDefault()))}."
        val node = compose.onNodeWithText(label).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertVisibleLinesFit(layout)
        compose.onNodeWithText("Renews on", substring = true).assertDoesNotExist()
    }

    private fun assertVisibleLinesFit(layout: TextLayoutResult) {
        // Compose can retain a wider paragraph constraint than the intrinsic Text node.
        // Check visible line bounds, not didOverflowWidth, which flags that unused space.
        assertFalse("Expiration must not lose lines", layout.multiParagraph.didExceedMaxLines)
        for (line in 0 until layout.lineCount) {
            assertFalse("Expiration must not be ellipsized", layout.isLineEllipsized(line))
            assertTrue("Expiration must fit the left edge", layout.getLineLeft(line) >= -1f)
            assertTrue("Expiration must fit the right edge", layout.getLineRight(line) <= layout.size.width + 1f)
            assertTrue("Expiration must fit vertically", layout.getLineBottom(line) <= layout.size.height + 1f)
        }
    }

    private fun render(
        dark: Boolean,
        fontScale: Float,
        expiration: InstantValue?,
    ) {
        val status =
            BillingStatus(
                productCode = "kanban_tasker",
                accountId = "synthetic-complimentary-account",
                planCode = "personal_monthly",
                subscriptionStatus = "active",
                accessSource = "complimentary",
                managementMode = "complimentary",
                accessGrantType = "store_review",
                accessExpiresAt = expiration,
            )
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                    BillingScreen(
                        state =
                            BillingUiState(
                                overview = BillingOverview(status = status),
                                playState = PlayStoreState.Disabled,
                                loading = false,
                            ),
                        canPurchase = { false },
                        onPurchase = {},
                        onManage = {},
                        onRefresh = {},
                        onBack = {},
                    )
                }
            }
        }
    }
}
