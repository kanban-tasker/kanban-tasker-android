@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.billing.PlayPurchaseEvent
import com.johnsontech.kanbantasker.core.billing.PlayPurchaseRecoveryResult
import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BillingAiCredits
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.PlayProductType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

class PendingPurchaseReconciliationTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `visible billing reconciles a declined pending purchase without manual refresh`() =
        runTest(dispatcher) {
            val personal = personalOverview()
            val repository = FakeBillingRepository(personal)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            viewModel.setBillingVisible(true)
            initialRefresh.complete(Outcome.Success(personal))
            runCurrent()

            assertTrue(viewModel.beginPurchase(CREDIT_PRODUCT_ID))
            playBilling.recoveryResult = pendingRecovery()
            playBilling.events.emit(PlayPurchaseEvent.Pending(CREDIT_PRODUCT_ID))
            runCurrent()

            assertEquals(
                BillingPurchaseStage.PENDING_PAYMENT,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )
            assertEquals(
                "Purchase pending. Credits are added only after Google Play confirms payment.",
                viewModel.state.value.message,
            )
            playBilling.recoveryResult = PlayPurchaseRecoveryResult()
            advanceTimeBy(15_000L)
            runCurrent()

            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertEquals("Payment was declined or canceled. No credits were added.", viewModel.state.value.message)
            assertTrue(viewModel.canPurchase(creditOffer()))
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `failed play query retains pending purchase for a later reconciliation`() =
        runTest(dispatcher) {
            val personal = personalOverview()
            val repository = FakeBillingRepository(personal)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            viewModel.setBillingVisible(true)
            initialRefresh.complete(Outcome.Success(personal))
            runCurrent()

            assertTrue(viewModel.beginPurchase(CREDIT_PRODUCT_ID))
            playBilling.events.emit(PlayPurchaseEvent.Pending(CREDIT_PRODUCT_ID))
            runCurrent()
            playBilling.recoveryResult = PlayPurchaseRecoveryResult(unavailableMessage = "Play unavailable")
            advanceTimeBy(15_000L)
            runCurrent()

            assertEquals(
                BillingPurchaseStage.PENDING_PAYMENT,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )
            assertFalse(viewModel.canPurchase(creditOffer()))
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `pending reconciliation backs off to a five minute visible-screen cadence`() {
        assertEquals(15_000L, PendingPurchaseReconciliationPolicy.delayForAttempt(0))
        assertEquals(180_000L, PendingPurchaseReconciliationPolicy.delayForAttempt(5))
        assertEquals(300_000L, PendingPurchaseReconciliationPolicy.delayForAttempt(6))
        assertEquals(300_000L, PendingPurchaseReconciliationPolicy.delayForAttempt(100))
    }

    @Test
    fun `pending reconciliation policy clears only an absent pending product`() {
        val progress =
            BillingPurchaseProgress(
                productId = CREDIT_PRODUCT_ID,
                productType = PlayProductType.ONE_TIME,
                stage = BillingPurchaseStage.PENDING_PAYMENT,
            )

        assertTrue(PendingPurchaseReconciliationPolicy.shouldClear(progress, PlayPurchaseRecoveryResult()))
        assertFalse(PendingPurchaseReconciliationPolicy.shouldClear(progress, pendingRecovery()))
        assertFalse(
            PendingPurchaseReconciliationPolicy.shouldClear(
                progress,
                PlayPurchaseRecoveryResult(stagedProductIds = setOf(CREDIT_PRODUCT_ID)),
            ),
        )
        assertFalse(
            PendingPurchaseReconciliationPolicy.shouldClear(
                progress,
                PlayPurchaseRecoveryResult(unavailableMessage = "Play unavailable"),
            ),
        )
    }

    @Test
    fun `pending messaging distinguishes subscriptions from credit packs`() {
        val creditState =
            PendingPurchasePresentationPolicy.apply(
                current = BillingUiState(),
                productId = CREDIT_PRODUCT_ID,
                offers = listOf(creditOffer()),
                alreadyDelivered = false,
            )
        val subscriptionState =
            PendingPurchasePresentationPolicy.apply(
                current = BillingUiState(),
                productId = SUBSCRIPTION_PRODUCT_ID,
                offers = listOf(subscriptionOffer()),
                alreadyDelivered = false,
            )

        assertEquals(
            "Purchase pending. Credits are added only after Google Play confirms payment.",
            creditState.message,
        )
        assertEquals(
            "Subscription pending. Personal activates only after Google Play confirms payment.",
            subscriptionState.message,
        )
    }

    private fun viewModel(
        repository: FakeBillingRepository,
        playBilling: FakePlayBillingManager,
    ) = BillingViewModel(
        availability = allowedAiRegion(),
        repository = repository,
        playBilling = playBilling,
        environment =
            EnvironmentConfig(
                name = "test",
                apiBaseUrl = "https://api.example.test/",
                webBaseUrl = "https://example.test/",
                applicationId = "test",
                versionName = "test",
                playBillingEnabled = true,
            ),
    )

    private fun personalOverview() =
        BillingOverview(
            status =
                BillingStatus(
                    productCode = "kanban_tasker",
                    accountId = "test",
                    planCode = "personal",
                    subscriptionStatus = "active",
                    provider = "google_play",
                ),
            aiCredits =
                BillingAiCredits(
                    aiEnabled = true,
                    monthlyIncludedAmount = 250,
                    monthlyIncludedRemaining = 250,
                    totalRemaining = 250,
                    currentPeriodIncludedGranted = 250,
                    totalIncludedRemaining = 250,
                    rolloverEnabled = true,
                    refreshesAt = InstantValue(Instant.parse("2026-09-11T00:00:00Z")),
                ),
        )

    private fun creditOffer() =
        PlayStoreOffer(
            productId = CREDIT_PRODUCT_ID,
            productType = PlayProductType.ONE_TIME,
            title = "500 AI Credits",
            description = "500 AI Credits",
            formattedPrice = "\$4.99",
        )

    private fun subscriptionOffer() =
        PlayStoreOffer(
            productId = SUBSCRIPTION_PRODUCT_ID,
            productType = PlayProductType.SUBSCRIPTION,
            title = "Personal",
            description = "Personal subscription",
            formattedPrice = "\$7.99",
            basePlanId = "monthly",
        )

    private fun pendingRecovery() =
        PlayPurchaseRecoveryResult(
            recognizedProductIds = setOf(CREDIT_PRODUCT_ID),
            pendingProductIds = setOf(CREDIT_PRODUCT_ID),
        )

    private companion object {
        const val CREDIT_PRODUCT_ID = "ai_credits_500"
        const val SUBSCRIPTION_PRODUCT_ID = "personal_monthly"
    }
}
