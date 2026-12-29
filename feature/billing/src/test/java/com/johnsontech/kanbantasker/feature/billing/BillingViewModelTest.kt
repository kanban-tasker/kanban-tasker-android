@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.billing.PlayBillingManager
import com.johnsontech.kanbantasker.core.billing.PlayPurchaseDeferralReason
import com.johnsontech.kanbantasker.core.billing.PlayPurchaseEvent
import com.johnsontech.kanbantasker.core.billing.PlayPurchaseRecoveryResult
import com.johnsontech.kanbantasker.core.billing.PlayStoreOffer
import com.johnsontech.kanbantasker.core.billing.PlayStoreState
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.AttachmentStorageUsage
import com.johnsontech.kanbantasker.core.model.BillingAiCredits
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.GooglePlayCatalog
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseContext
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseResult
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.PlayProductType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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

@Suppress("LargeClass")
class BillingViewModelTest {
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
    fun serverOnlyRefreshImmediatelyPicksUpDisabledBillingWithoutPlayRecovery() =
        runTest(dispatcher) {
            val initial = overview("studio").copy(billingEnabled = true)
            val disabled = BillingOverview(status = BillingStatus("example", "fixture", null, "disabled"), billingEnabled = false)
            val repository = FakeBillingRepository(initial)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(initial))
            repository.nextRefresh = CompletableDeferred(Outcome.Success(disabled))
            val play = FakePlayBillingManager()
            play.state.value = PlayStoreState.Disabled
            play.recoveryResult = PlayPurchaseRecoveryResult(unavailableMessage = "Google Play is not connected.")
            val model =
                BillingViewModel(
                    repository,
                    play,
                    EnvironmentConfig("community", "https://api.example.test/", "https://example.test/", "org.example", "test", false),
                    AiAvailabilityRepository { AiAvailability(true, null, "test") },
                )
            runCurrent()
            model.setBillingVisible(true)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)
            assertEquals(initial, model.state.value.overview)
            assertEquals(null, model.state.value.message)
            model.refresh()
            runCurrent()
            assertEquals(2, repository.refreshCallCount)
            assertEquals(disabled, model.state.value.overview)
            assertEquals(null, model.state.value.message)
            assertFalse(model.state.value.refreshing)
            assertFalse(model.canPurchase(subscriptionOffer()))
            assertEquals(0, play.connectCalls)
            assertTrue(play.recoveryModes.isEmpty())
            model.setBillingVisible(false)
        }

    @Test
    fun `region refresh hides credit offers until newest decision completes`() =
        runTest(dispatcher) {
            val personal = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(personal)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            val older = CompletableDeferred<AiAvailability>()
            var checks = 0
            val region =
                AiAvailabilityRepository {
                    if (++checks == 1) older.await() else AiAvailability(false, "ai_region_unsupported", "test")
                }
            val model = viewModel(repository, availability = region)
            runCurrent()
            assertFalse(model.canPurchase(creditOffer()))

            model.region.refresh()
            runCurrent()
            older.complete(AiAvailability(true, null, "test"))
            runCurrent()

            assertEquals(
                "ai_region_unsupported",
                model.state.value.regionalAvailability
                    ?.reason,
            )
            assertFalse(model.canPurchase(creditOffer()))
            assertEquals(personal, model.state.value.overview)
        }

    @Test
    fun `declined payment clears progress and explicit next purchase can complete`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(free))
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            assertTrue(viewModel.beginPurchase("personal_monthly"))
            val recoveriesBeforeDecline = playBilling.recoveryModes.size
            val decline = "Your payment was declined. Choose another payment method in Google Play and try again."

            playBilling.events.emit(PlayPurchaseEvent.Failed(decline))
            runCurrent()

            assertEquals(decline, viewModel.state.value.message)
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertEquals(free, viewModel.state.value.overview)
            assertTrue(viewModel.canPurchase(subscriptionOffer()))
            assertEquals(recoveriesBeforeDecline, playBilling.recoveryModes.size)

            assertTrue(viewModel.beginPurchase("personal_monthly"))
            assertEquals(null, viewModel.state.value.message)
            val personal = overview("personal", provider = "google_play")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            playBilling.events.emit(PlayPurchaseEvent.Delivered("personal_monthly"))
            runCurrent()

            assertEquals(personal, viewModel.state.value.overview)
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `refresh retains the last overview and exposes non-destructive progress`() =
        runTest(dispatcher) {
            val initial = overview("personal")
            val refreshed = overview("personal_monthly")
            val repository = FakeBillingRepository(initial)
            val pendingRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = pendingRefresh

            val viewModel = viewModel(repository)
            runCurrent()

            assertEquals(initial, viewModel.state.value.overview)
            assertFalse(viewModel.state.value.loading)
            assertTrue(viewModel.state.value.refreshing)

            pendingRefresh.complete(Outcome.Success(refreshed))
            runCurrent()

            assertEquals(refreshed, viewModel.state.value.overview)
            assertFalse(viewModel.state.value.loading)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `refresh failure retains the last overview and shows a warning`() =
        runTest(dispatcher) {
            val initial = overview("personal")
            val repository = FakeBillingRepository(initial)
            val pendingRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = pendingRefresh

            val viewModel = viewModel(repository)
            runCurrent()
            pendingRefresh.complete(Outcome.Failure(AppError.Network("Billing refresh failed")))
            runCurrent()

            assertEquals(initial, viewModel.state.value.overview)
            assertEquals("Billing refresh failed", viewModel.state.value.message)
            assertFalse(viewModel.state.value.loading)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `workspace startup still checks Play but waits for Billing before loading unused details`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(null)
            val play = FakePlayBillingManager()
            val model = viewModel(repository, play)
            runCurrent()
            assertEquals(listOf(true), play.recoveryModes)
            assertEquals(0, repository.refreshCallCount)
            assertFalse(model.canPurchase(subscriptionOffer()))

            val paid = overview("personal", provider = "stripe")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(paid))
            model.setBillingVisible(true)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)
            assertEquals(paid, model.state.value.overview)
            assertFalse(model.state.value.loading)
            model.setBillingVisible(false)
        }

    @Test
    fun `an unrelated credit read cannot satisfy the deferred first Play reconciliation`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(null)
            val play = FakePlayBillingManager()
            val model = viewModel(repository, play)
            runCurrent()
            repository.overview.value = overview("free")
            runCurrent()
            assertEquals(
                "free",
                model.state.value.overview
                    ?.status
                    ?.planCode,
            )
            assertEquals(0, repository.refreshCallCount)

            val paid = overview("personal", provider = "google_play")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(paid))
            model.setBillingVisible(true)
            model.setBillingVisible(true)
            runCurrent()
            assertEquals(listOf(true, true), play.recoveryModes)
            assertEquals(1, repository.refreshCallCount)
            assertEquals(paid, model.state.value.overview)
            model.setBillingVisible(false)
        }

    @Test
    fun `outbox activity refreshes access even without a Play product event`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(null)
            val current = overview("free")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(current))
            val play = FakePlayBillingManager()
            play.recoveryResult = PlayPurchaseRecoveryResult(hadPendingDelivery = true)
            val model = viewModel(repository, play)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)
            assertEquals(current, model.state.value.overview)
        }

    @Test
    fun `recovered credits refresh before visiting Billing even without a startup overview`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(null)
            val paid = overview("personal", provider = "stripe").copy(aiCredits = BillingAiCredits(totalRemaining = 500))
            repository.nextRefresh = CompletableDeferred(Outcome.Success(paid))
            val play = FakePlayBillingManager()
            play.recoveryResult = PlayPurchaseRecoveryResult(deliveredProductIds = setOf("ai_credits_500"))
            val model = viewModel(repository, play)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)
            assertEquals(
                500,
                model.state.value.overview
                    ?.aiCredits
                    ?.totalRemaining,
            )
        }

    @Test
    fun `unavailable Play still loads account details after workspace only startup`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(null)
            val paid = overview("personal", provider = "stripe")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(paid))
            val play = FakePlayBillingManager()
            play.recoveryResult = PlayPurchaseRecoveryResult(unavailableMessage = "Play unavailable")
            val model = viewModel(repository, play)
            runCurrent()
            model.setBillingVisible(true)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)
            assertEquals(paid, model.state.value.overview)
            assertFalse(model.canPurchase(subscriptionOffer()))
            model.setBillingVisible(false)
        }

    @Test
    fun `offline Play preserves fresh plan and storage but withholds unsettled credits until the period is ready`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(null)
            val pending =
                overview("personal", provider = "google_play", includedPeriodReady = false)
                    .copy(storageUsage = AttachmentStorageUsage(usedBytes = 10L, limitBytes = 100L))
            repository.nextRefresh = CompletableDeferred(Outcome.Success(pending))
            val play = FakePlayBillingManager()
            play.offers.value = listOf(creditOffer(), subscriptionOffer())
            play.recoveryResult = PlayPurchaseRecoveryResult(unavailableMessage = "Play unavailable")
            val model = viewModel(repository, play)
            runCurrent()
            model.setBillingVisible(true)
            advanceTimeBy(15_000L)
            runCurrent()

            assertEquals(pending.copy(aiCredits = null), model.state.value.overview)
            assertEquals("Play unavailable", model.state.value.message)
            assertFalse(model.state.value.loading)
            assertFalse(model.state.value.refreshing)
            assertFalse(model.beginPurchase("personal_monthly"))
            assertFalse(model.beginPurchase("ai_credits_500"))
            assertEquals(listOf(true), play.recoveryModes)
            assertEquals(1, repository.refreshCallCount)

            val complete = overview("personal", provider = "google_play")
            repository.overview.value = complete
            play.state.value = PlayStoreState.Ready
            runCurrent()
            assertEquals(complete, model.state.value.overview)
            assertEquals(PlayStoreState.Unavailable("Play unavailable"), model.state.value.playState)
            assertFalse(model.beginPurchase("ai_credits_500"))

            play.recoveryResult = PlayPurchaseRecoveryResult()
            repository.nextRefresh = CompletableDeferred(Outcome.Success(complete))
            model.refresh()
            runCurrent()
            assertEquals(PlayStoreState.Ready, model.state.value.playState)
            assertTrue(model.canPurchase(creditOffer()))
            model.setBillingVisible(false)
        }

    @Test
    fun `revoked overview clears plan and credit details during a Play outage`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(null)
            val paid = overview("personal", provider = "google_play")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(paid))
            val play = FakePlayBillingManager()
            play.recoveryResult = PlayPurchaseRecoveryResult(unavailableMessage = "Play unavailable")
            val model = viewModel(repository, play)
            runCurrent()
            assertEquals(paid, model.state.value.overview)

            repository.overview.value = null
            runCurrent()
            assertEquals(null, model.state.value.overview)
            assertFalse(model.canPurchase(creditOffer()))
            assertFalse(model.canPurchase(subscriptionOffer()))
            assertEquals(1, repository.refreshCallCount)
        }

    @Test
    fun `first visibility shares initialization and later returns still refresh`() =
        runTest(dispatcher) {
            val initial = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(initial)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(initial))
            val viewModel = viewModel(repository)
            runCurrent()
            viewModel.setBillingVisible(true)
            viewModel.setBillingVisible(true)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)

            viewModel.setBillingVisible(false)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(initial))
            viewModel.setBillingVisible(true)
            runCurrent()
            assertEquals(2, repository.refreshCallCount)
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `first visibility retries an already failed initial refresh`() =
        runTest(dispatcher) {
            val initial = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(initial)
            repository.nextRefresh = CompletableDeferred(Outcome.Failure(AppError.Network("Try again")))
            val viewModel = viewModel(repository)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)

            repository.nextRefresh = CompletableDeferred(Outcome.Success(initial))
            viewModel.setBillingVisible(true)
            runCurrent()
            assertEquals(2, repository.refreshCallCount)
            assertEquals(initial, viewModel.state.value.overview)
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `first visibility does not repeat unavailable Play recovery`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(overview("personal", provider = "google_play"))
            val play = FakePlayBillingManager()
            play.recoveryResult = PlayPurchaseRecoveryResult(unavailableMessage = "Play is unavailable")
            val viewModel = viewModel(repository, play)
            runCurrent()
            assertEquals(1, play.connectCalls)
            assertEquals(0, repository.refreshCallCount)
            viewModel.setBillingVisible(true)
            runCurrent()
            assertEquals(1, play.connectCalls)
            assertEquals(0, repository.refreshCallCount)
            assertEquals("Play is unavailable", viewModel.state.value.message)
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `first visibility does not duplicate a pending initial refresh`() =
        runTest(dispatcher) {
            val initial = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(initial)
            val pending = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = pending
            val viewModel = viewModel(repository)
            runCurrent()
            viewModel.setBillingVisible(true)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)
            pending.complete(Outcome.Success(initial))
            runCurrent()
            assertEquals(1, repository.refreshCallCount)
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `visible billing polls Kanban without querying Play`() =
        runTest(dispatcher) {
            val initial = overview("personal", provider = "google_play")
            val renewed =
                initial.copy(
                    aiCredits =
                        initial.aiCredits?.copy(
                            rolledOverIncludedRemaining = 250,
                            totalIncludedRemaining = 500,
                            totalRemaining = 500,
                        ),
                )
            val repository = FakeBillingRepository(initial)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(initial))
            runCurrent()

            viewModel.setBillingVisible(true)
            runCurrent()
            assertEquals(1, repository.refreshCallCount)
            val recoveryCount = playBilling.recoveryModes.size
            val connectCount = playBilling.connectCalls

            repository.nextRefresh = CompletableDeferred(Outcome.Success(renewed))
            advanceTimeBy(30_000L)
            runCurrent()

            assertEquals(renewed, viewModel.state.value.overview)
            assertEquals(recoveryCount, playBilling.recoveryModes.size)
            assertEquals(connectCount, playBilling.connectCalls)
            assertFalse(viewModel.state.value.refreshing)
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `visible billing poll retains the last overview when Kanban fails`() =
        runTest(dispatcher) {
            val initial = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(initial)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val viewModel = viewModel(repository)
            runCurrent()
            initialRefresh.complete(Outcome.Success(initial))
            runCurrent()

            viewModel.setBillingVisible(true)
            runCurrent()
            repository.nextRefresh =
                CompletableDeferred(Outcome.Failure(AppError.Network("Background refresh failed")))

            advanceTimeBy(30_000L)
            runCurrent()

            assertEquals(initial, viewModel.state.value.overview)
            assertEquals(null, viewModel.state.value.message)
            assertFalse(viewModel.state.value.refreshing)
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `visible billing poll reconciles an expired Play subscription before presenting free`() =
        runTest(dispatcher) {
            val personal = overview("personal", provider = "google_play")
            val free = overview("free")
            val repository = FakeBillingRepository(personal)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            playBilling.recoveryResult = PlayPurchaseRecoveryResult(recognizedProductIds = setOf("personal_monthly"))
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(personal))
            runCurrent()

            viewModel.setBillingVisible(true)
            runCurrent()
            val recoveryCount = playBilling.recoveryModes.size
            val visibleExpiryRefresh: CompletableDeferred<Outcome<BillingOverview>> =
                CompletableDeferred(Outcome.Success(free))
            val reconciledExpiryRefresh: CompletableDeferred<Outcome<BillingOverview>> =
                CompletableDeferred(Outcome.Success(free))
            repository.nextRefresh = visibleExpiryRefresh
            repository.nextRefresh = reconciledExpiryRefresh
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(inactiveSubscriptionProductIds = setOf("personal_monthly"))
            playBilling.eventOnRecovery = PlayPurchaseEvent.SubscriptionInactive("personal_monthly")

            advanceTimeBy(30_000L)
            runCurrent()

            assertEquals(free, viewModel.state.value.overview)
            assertTrue(playBilling.recoveryModes.size > recoveryCount)
            assertTrue(
                viewModel.state.value.playOwnedProductIds
                    .isEmpty(),
            )
            assertTrue(
                viewModel.state.value.playOwnershipSyncPendingIds
                    .isEmpty(),
            )
            assertTrue(viewModel.canPurchase(subscriptionOffer()))
            viewModel.setBillingVisible(false)
        }

    @Test
    fun `visible billing poll stops off screen and skips active purchases`() =
        runTest(dispatcher) {
            val initial = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(initial)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(initial))
            runCurrent()

            viewModel.setBillingVisible(true)
            runCurrent()
            val refreshesBeforePurchase = repository.refreshCallCount
            assertTrue(viewModel.beginPurchase("ai_credits_500"))

            advanceTimeBy(30_000L)
            runCurrent()
            assertEquals(refreshesBeforePurchase, repository.refreshCallCount)

            viewModel.setBillingVisible(false)
            advanceTimeBy(30_000L)
            runCurrent()
            assertEquals(refreshesBeforePurchase, repository.refreshCallCount)
        }

    @Test
    fun `google play personal downgrade is reconciled before free purchase actions can appear`() =
        runTest(dispatcher) {
            val personal = overview("personal", provider = "google_play")
            val free = overview("free")
            val repository = FakeBillingRepository(personal)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val viewModel = viewModel(repository)
            runCurrent()
            initialRefresh.complete(Outcome.Success(personal))
            runCurrent()

            val reconciliation = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = reconciliation
            repository.overview.value = free
            runCurrent()

            assertEquals(personal, viewModel.state.value.overview)
            assertTrue(viewModel.state.value.refreshing)
            assertFalse(viewModel.canPurchase(subscriptionOffer()))

            reconciliation.complete(Outcome.Success(free))
            runCurrent()

            assertEquals(free, viewModel.state.value.overview)
            assertFalse(viewModel.state.value.refreshing)
            assertEquals(null, viewModel.state.value.message)
        }

    @Test
    fun `manual refresh reconciles google play ownership before applying free`() =
        runTest(dispatcher) {
            val personal = overview("personal", provider = "google_play")
            val free = overview("free")
            val repository = FakeBillingRepository(personal)
            val firstRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.refreshes.add(firstRefresh)
            val playBilling = FakePlayBillingManager()

            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            firstRefresh.complete(Outcome.Success(free))
            runCurrent()

            assertEquals(free, viewModel.state.value.overview)
            assertFalse(viewModel.state.value.refreshing)
            assertEquals(null, viewModel.state.value.message)
            assertTrue(playBilling.recoveryModes.contains(true))
        }

    @Test
    fun `initial refresh restores a play owned subscription before presenting free`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(overview("free"))
            val refresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = refresh
            val playBilling = FakePlayBillingManager()
            val viewModel = viewModel(repository, playBilling)
            runCurrent()

            assertTrue(playBilling.recoveryModes.contains(true))
            assertTrue(viewModel.state.value.loading || viewModel.state.value.refreshing)

            val personal = overview("personal", provider = "google_play")
            refresh.complete(Outcome.Success(personal))
            runCurrent()

            assertEquals(personal, viewModel.state.value.overview)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `ownership query failure retains the last overview and blocks a new purchase`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val unusedRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = unusedRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.state.value = PlayStoreState.Unavailable("Google Play is temporarily unavailable.")
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    unavailableMessage = "Google Play is temporarily unavailable.",
                )
            playBilling.offers.value = listOf(subscriptionOffer())

            val viewModel = viewModel(repository, playBilling)
            runCurrent()

            assertEquals(free, viewModel.state.value.overview)
            assertEquals("Google Play is temporarily unavailable.", viewModel.state.value.message)
            assertFalse(viewModel.canPurchase(subscriptionOffer()))
            assertFalse(unusedRefresh.isCompleted)
        }

    @Test
    fun `play owned subscription remains blocked while server overview is free`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val refresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = refresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    recognizedProductIds = setOf("personal_monthly"),
                    deliveredProductIds = setOf("personal_monthly"),
                )

            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            refresh.complete(Outcome.Success(free))
            runCurrent()

            assertEquals(setOf("personal_monthly"), viewModel.state.value.playOwnedProductIds)
            assertFalse(viewModel.canPurchase(subscriptionOffer()))
        }

    @Test
    fun `unverified historical subscription blocks checkout without becoming owned or showing progress`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val refresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = refresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    unverifiedSubscriptionProductIds = setOf("personal_monthly"),
                    verificationRetryAt = mapOf("personal_monthly" to Instant.ofEpochSecond(17)),
                )

            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            refresh.complete(Outcome.Success(free))
            runCurrent()

            assertEquals(emptySet<String>(), viewModel.state.value.playOwnedProductIds)
            assertEquals(setOf("personal_monthly"), viewModel.state.value.playUnverifiedSubscriptionProductIds)
            assertEquals(Instant.ofEpochSecond(17), viewModel.state.value.playVerificationRetryAt["personal_monthly"])
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.canPurchase(subscriptionOffer()))

            playBilling.recoveryResult = PlayPurchaseRecoveryResult(inactiveSubscriptionProductIds = setOf("personal_monthly"))
            repository.nextRefresh = CompletableDeferred(Outcome.Success(free))
            viewModel.refresh()
            runCurrent()

            val refreshed = viewModel.state.value
            assertTrue(refreshed.playVerificationRetryAt.isEmpty())
            assertTrue(refreshed.playUnverifiedSubscriptionProductIds.isEmpty())
            assertEquals(free, refreshed.overview)
        }

    @Test
    fun `already owned checkout response blocks duplicate subscription while server remains free`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()

            val ownershipRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = ownershipRefresh
            playBilling.events.emit(PlayPurchaseEvent.OwnedSubscriptionNeedsSync("personal_monthly"))
            runCurrent()
            ownershipRefresh.complete(Outcome.Success(free))
            runCurrent()
            val synchronizedRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = synchronizedRefresh

            assertEquals(setOf("personal_monthly"), viewModel.state.value.playOwnedProductIds)
            assertEquals(setOf("personal_monthly"), viewModel.state.value.playOwnershipSyncPendingIds)
            assertEquals(
                BillingPurchaseStage.CONFIRMING_ACCESS,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )
            assertFalse(viewModel.canPurchase(subscriptionOffer()))
            assertEquals(null, viewModel.state.value.message)

            advanceTimeBy(1_000L)
            runCurrent()
            synchronizedRefresh.complete(Outcome.Success(overview("personal", provider = "google_play")))
            runCurrent()
        }

    @Test
    fun `late owned signal cannot reopen activation after authoritative Personal is ready`() {
        val personal = overview("personal", provider = "google_play")
        val current = BillingUiState(overview = personal, loading = false)

        val updated = BillingPlayOwnershipPolicy.owned(current, "personal_monthly")

        assertEquals(personal, updated.overview)
        assertEquals(null, updated.purchaseProgress)
        assertTrue("personal_monthly" in updated.playOwnedProductIds)
        assertTrue(updated.playOwnershipSyncPendingIds.isEmpty())
        assertEquals(null, updated.message)
    }

    @Test
    fun `late deferred delivery cannot reopen activation after authoritative Personal is ready`() {
        val personal = overview("personal", provider = "google_play")
        val current = BillingUiState(overview = personal, loading = false)

        val updated =
            BillingDeferredDeliveryPolicy.begin(
                current = current,
                productId = "personal_monthly",
                offers = listOf(subscriptionOffer()),
            )

        assertEquals(current, updated)
    }

    @Test
    fun `transient subscription delivery retries automatically until authoritative Personal is ready`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()
            assertTrue(viewModel.beginPurchase("personal_monthly"))

            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    recognizedProductIds = setOf("personal_monthly"),
                    stagedProductIds = setOf("personal_monthly"),
                )
            playBilling.eventOnRecovery = PlayPurchaseEvent.DeliveryDeferred("personal_monthly")
            val recoveriesBeforeRetry = playBilling.recoveryModes.size
            repeat(5) {
                playBilling.events.emit(PlayPurchaseEvent.DeliveryDeferred("personal_monthly"))
            }
            runCurrent()

            assertFalse(viewModel.state.value.refreshing)
            advanceTimeBy(9_999L)
            runCurrent()
            assertEquals(recoveriesBeforeRetry, playBilling.recoveryModes.size)
            advanceTimeBy(1L)
            runCurrent()

            assertEquals(recoveriesBeforeRetry + 1, playBilling.recoveryModes.size)
            assertEquals(true, playBilling.recoveryRefreshOverview.last())

            assertEquals(
                BillingPurchaseStage.CONFIRMING_ACCESS,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )
            assertEquals(null, viewModel.state.value.message)

            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    recognizedProductIds = setOf("personal_monthly"),
                    deliveredProductIds = setOf("personal_monthly"),
                )
            playBilling.eventOnRecovery = PlayPurchaseEvent.Delivered("personal_monthly")
            repository.nextRefresh =
                CompletableDeferred(Outcome.Success(overview("personal", provider = "google_play")))
            advanceTimeBy(20_000L)
            runCurrent()

            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `server processing delivery retries after authoritative Personal overview completes presentation`() =
        runTest(dispatcher) {
            val free = overview("free")
            val personal = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(free)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(free))
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            assertTrue(viewModel.beginPurchase("personal_monthly"))

            playBilling.events.emit(
                PlayPurchaseEvent.DeliveryDeferred(
                    productId = "personal_monthly",
                    reason = PlayPurchaseDeferralReason.SERVER_PROCESSING,
                ),
            )
            runCurrent()
            repository.overview.value = personal
            runCurrent()

            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertEquals(null, viewModel.state.value.message)
            val recoveriesBeforeRetry = playBilling.recoveryModes.size
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    recognizedProductIds = setOf("personal_monthly"),
                    deliveredProductIds = setOf("personal_monthly"),
                )
            playBilling.eventOnRecovery = PlayPurchaseEvent.Delivered("personal_monthly")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))

            advanceTimeBy(1_999L)
            runCurrent()
            assertEquals(recoveriesBeforeRetry, playBilling.recoveryModes.size)
            advanceTimeBy(1L)
            runCurrent()

            assertEquals(recoveriesBeforeRetry + 1, playBilling.recoveryModes.size)
            assertEquals(false, playBilling.recoveryModes.last())
            assertEquals(true, playBilling.recoveryRefreshOverview.last())
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertEquals(null, viewModel.state.value.message)
        }

    @Test
    fun `ready Personal overview clears stale transient Play synchronization copy`() {
        val personal = overview("personal", provider = "google_play")
        val observed =
            BillingObservedOverviewPolicy.apply(
                current =
                    BillingUiState(
                        overview = personal,
                        message = "Google Play confirmed the purchase. Completing delivery...",
                    ),
                overview = personal,
            )

        assertEquals(null, observed.message)
    }

    @Test
    fun `persistent Play contention leaves room for purchase context in the first checkout window`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(free))
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            assertTrue(viewModel.beginPurchase("personal_monthly"))
            val busy = PlayPurchaseEvent.DeliveryDeferred("personal_monthly", PlayPurchaseDeferralReason.SERVER_PROCESSING)
            val baseline = playBilling.recoveryModes.size

            // One initial verification plus three scheduled retries fit alongside the purchase context.
            playBilling.events.emit(busy)
            runCurrent()
            for ((attempt, delay) in listOf(2_000L, 5_000L, 20_000L).withIndex()) {
                playBilling.eventOnRecovery = busy
                advanceTimeBy(delay)
                runCurrent()
                assertEquals(baseline + attempt + 1, playBilling.recoveryModes.size)
            }
            advanceTimeBy(33_000L)
            runCurrent()
            assertEquals(baseline + 3, playBilling.recoveryModes.size)
            advanceTimeBy(7_000L)
            runCurrent()
            assertEquals(baseline + 4, playBilling.recoveryModes.size)
        }

    @Test
    fun `server processing contention retries quickly without changing transient outage backoff`() {
        assertEquals(2_000L, BillingDeliveryRetryPolicy.delayForAttempt(0, PlayPurchaseDeferralReason.SERVER_PROCESSING))
        assertEquals(5_000L, BillingDeliveryRetryPolicy.delayForAttempt(1, PlayPurchaseDeferralReason.SERVER_PROCESSING))
        assertEquals(10_000L, BillingDeliveryRetryPolicy.delayForAttempt(0, PlayPurchaseDeferralReason.TRANSIENT_FAILURE))
    }

    @Test
    fun `Publisher outage preserves one monotonic credit delivery state`() =
        runTest(dispatcher) {
            val personal = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(personal)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            val creditOffer = creditOffer()
            playBilling.offers.value = listOf(creditOffer)
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(personal))
            runCurrent()

            assertTrue(viewModel.beginPurchase(creditOffer.productId))
            playBilling.events.emit(PlayPurchaseEvent.DeliveryDeferred(creditOffer.productId))
            runCurrent()
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    recognizedProductIds = setOf(creditOffer.productId),
                    stagedProductIds = setOf(creditOffer.productId),
                    unavailableMessage = "Publisher verification is temporarily unavailable.",
                )

            viewModel.refresh()
            runCurrent()

            assertEquals(
                BillingPurchaseProgress(
                    productId = creditOffer.productId,
                    productType = PlayProductType.ONE_TIME,
                    stage = BillingPurchaseStage.CONFIRMING_ACCESS,
                ),
                viewModel.state.value.purchaseProgress,
            )
            assertEquals(null, viewModel.state.value.message)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `voided purchase ends outage recovery and restores purchasing without another retry`() =
        runTest(dispatcher) {
            val personal = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(personal)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            val creditOffer = creditOffer()
            playBilling.offers.value = listOf(creditOffer)
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(personal))
            runCurrent()

            assertTrue(viewModel.beginPurchase(creditOffer.productId))
            playBilling.events.emit(PlayPurchaseEvent.DeliveryDeferred(creditOffer.productId))
            runCurrent()
            val recoveriesBeforeTerminalResult = playBilling.recoveryModes.size

            playBilling.events.emit(PlayPurchaseEvent.Voided(creditOffer.productId))
            runCurrent()

            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.state.value.refreshing)
            assertEquals("Google Play canceled this purchase. No credits were added.", viewModel.state.value.message)
            assertTrue(viewModel.canPurchase(creditOffer))

            advanceTimeBy(180_000L)
            runCurrent()
            assertEquals(recoveriesBeforeTerminalResult, playBilling.recoveryModes.size)
        }

    @Test
    fun `deferred delivery uses only the outbox retry scheduler`() {
        listOf(
            BillingPurchaseProgress("personal_monthly", PlayProductType.SUBSCRIPTION, BillingPurchaseStage.CONFIRMING_ACCESS),
            BillingPurchaseProgress("ai_credits_500", PlayProductType.ONE_TIME, BillingPurchaseStage.CONFIRMING_ACCESS),
        ).forEach { progress ->
            val overview =
                if (progress.productType == PlayProductType.SUBSCRIPTION) {
                    overview("free")
                } else {
                    overview("personal", provider = "google_play")
                }
            val decision =
                BillingRefreshPresentationPolicy.success(
                    BillingRefreshPresentationInput(
                        current =
                            BillingUiState(
                                overview = overview,
                                purchaseProgress = progress,
                                message = "Confirming your Google Play subscription status...",
                            ),
                        overview = overview,
                        subscriptionReconciliation = true,
                        purchaseConfirmation = false,
                        confirmationTriggered = true,
                        confirmationAttempt = 0,
                        purchaseRecovery =
                            PlayPurchaseRecoveryResult(
                                recognizedProductIds = setOf(progress.productId),
                                stagedProductIds = setOf(progress.productId),
                            ),
                    ),
                )

            assertEquals(progress, decision.state.purchaseProgress)
            assertEquals(null, decision.state.message)
            assertEquals(null, decision.retryDelayMillis)
            assertEquals(0, decision.nextConfirmationAttempt)
        }
    }

    @Test
    fun `authoritatively inactive restored subscription clears false ownership and progress`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()

            val ownershipRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = ownershipRefresh
            playBilling.events.emit(PlayPurchaseEvent.OwnedSubscriptionNeedsSync("personal_monthly"))
            runCurrent()
            assertTrue("personal_monthly" in viewModel.state.value.playOwnedProductIds)
            assertEquals(
                BillingPurchaseStage.CONFIRMING_ACCESS,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )

            playBilling.events.emit(PlayPurchaseEvent.SubscriptionInactive("personal_monthly"))
            runCurrent()
            ownershipRefresh.complete(Outcome.Success(free))
            runCurrent()

            assertTrue(
                viewModel.state.value.playOwnedProductIds
                    .isEmpty(),
            )
            assertTrue(
                viewModel.state.value.playOwnershipSyncPendingIds
                    .isEmpty(),
            )
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertEquals(null, viewModel.state.value.message)
        }

    @Test
    fun `subscription purchase exposes local progress before Google Play delivery`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(overview("free"))
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(overview("free")))
            runCurrent()

            assertTrue(viewModel.beginPurchase("personal_monthly"))
            assertEquals(
                BillingPurchaseStage.COMPLETING_WITH_PLAY,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )
            assertFalse(viewModel.canPurchase(subscriptionOffer()))
        }

    @Test
    fun `authoritative Personal observation completes subscription UI before delivery callback`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()

            assertTrue(viewModel.beginPurchase("personal_monthly"))
            val personal = overview("personal", provider = "google_play")
            repository.overview.value = personal
            runCurrent()

            assertEquals(personal, viewModel.state.value.overview)
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertEquals(null, viewModel.state.value.message)
        }

    @Test
    fun `delivered subscription remains in confirming state until authoritative refresh completes`() =
        runTest(dispatcher) {
            val repository = FakeBillingRepository(overview("free"))
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(overview("free")))
            runCurrent()
            assertTrue(viewModel.beginPurchase("personal_monthly"))

            val activationRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = activationRefresh
            playBilling.events.emit(PlayPurchaseEvent.Delivered("personal_monthly"))
            runCurrent()

            assertEquals(
                BillingPurchaseStage.CONFIRMING_ACCESS,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )
            assertTrue(viewModel.state.value.refreshing)

            val personal = overview("personal", provider = "google_play")
            activationRefresh.complete(Outcome.Success(personal))
            runCurrent()

            assertEquals(personal, viewModel.state.value.overview)
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `delivery during another refresh queues confirmation without clearing purchase progress`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()
            assertTrue(viewModel.beginPurchase("personal_monthly"))

            val unrelatedRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            val purchaseConfirmation = CompletableDeferred<Outcome<BillingOverview>>()
            repository.refreshes.add(unrelatedRefresh)
            repository.refreshes.add(purchaseConfirmation)
            viewModel.refresh()
            runCurrent()
            assertFalse(playBilling.recoveryModes.last())
            playBilling.events.emit(PlayPurchaseEvent.Delivered("personal_monthly"))
            runCurrent()

            unrelatedRefresh.complete(Outcome.Success(free))
            runCurrent()

            assertEquals(
                BillingPurchaseStage.CONFIRMING_ACCESS,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )
            assertTrue(viewModel.state.value.refreshing)

            val personal = overview("personal", provider = "google_play")
            purchaseConfirmation.complete(Outcome.Success(personal))
            runCurrent()

            assertEquals(personal, viewModel.state.value.overview)
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `purchase confirmation does not resubmit an acknowledged subscription`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()
            assertTrue(viewModel.beginPurchase("personal_monthly"))

            val firstOverview = CompletableDeferred<Outcome<BillingOverview>>()
            val confirmedOverview = CompletableDeferred<Outcome<BillingOverview>>()
            repository.refreshes.add(firstOverview)
            repository.refreshes.add(confirmedOverview)
            playBilling.events.emit(PlayPurchaseEvent.Delivered("personal_monthly"))
            runCurrent()

            firstOverview.complete(Outcome.Success(free))
            runCurrent()

            advanceTimeBy(1_000L)
            runCurrent()
            assertEquals(false, playBilling.recoveryModes.last())
            confirmedOverview.complete(Outcome.Success(overview("personal", provider = "google_play")))
            runCurrent()

            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `delivery during refresh does not issue a redundant follow-up after Personal is ready`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()
            assertTrue(viewModel.beginPurchase("personal_monthly"))

            val activationRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = activationRefresh
            viewModel.refresh()
            runCurrent()
            playBilling.events.emit(PlayPurchaseEvent.Delivered("personal_monthly"))
            runCurrent()

            val personal = overview("personal", provider = "google_play")
            activationRefresh.complete(Outcome.Success(personal))
            runCurrent()

            assertEquals(personal, viewModel.state.value.overview)
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertTrue(repository.refreshes.isEmpty())
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `personal activation retains the last complete overview until included period is ready`() {
        val free = overview("free")
        val incompletePersonal = overview("personal", provider = "google_play", includedPeriodReady = false)
        val current =
            BillingUiState(
                overview = free,
                loading = false,
                purchaseProgress =
                    BillingPurchaseProgress(
                        productId = "personal_monthly",
                        productType = PlayProductType.SUBSCRIPTION,
                        stage = BillingPurchaseStage.CONFIRMING_ACCESS,
                    ),
            )

        val decision =
            BillingRefreshPresentationPolicy.success(
                BillingRefreshPresentationInput(
                    current = current,
                    overview = incompletePersonal,
                    subscriptionReconciliation = false,
                    purchaseConfirmation = true,
                    confirmationTriggered = false,
                    confirmationAttempt = 0,
                ),
            )

        assertEquals(free, decision.state.overview)
        assertEquals(BillingPurchaseStage.CONFIRMING_ACCESS, decision.state.purchaseProgress?.stage)
        assertTrue(decision.state.refreshing)
        assertEquals(null, decision.state.message)
        assertEquals(1_000L, decision.retryDelayMillis)
    }

    @Test
    fun `owned renewal retains active personal while an inactive overview is synchronizing`() {
        val personal = overview("personal", provider = "google_play")
        val free = overview("free")
        val decision =
            BillingRefreshPresentationPolicy.success(
                BillingRefreshPresentationInput(
                    current =
                        BillingUiState(
                            overview = personal,
                            playOwnedProductIds = setOf("personal_monthly"),
                            loading = false,
                        ),
                    overview = free,
                    subscriptionReconciliation = true,
                    purchaseConfirmation = false,
                    confirmationTriggered = false,
                    confirmationAttempt = 0,
                ),
            )

        assertEquals(personal, decision.state.overview)
        assertTrue(decision.state.refreshing)
        assertEquals("Google Play is synchronizing your Personal renewal...", decision.state.message)
        assertEquals(1_000L, decision.retryDelayMillis)
    }

    @Test
    fun `owned renewal stops retaining personal after bounded reconciliation attempts`() {
        val personal = overview("personal", provider = "google_play")
        val free = overview("free")
        val decision =
            BillingRefreshPresentationPolicy.success(
                BillingRefreshPresentationInput(
                    current =
                        BillingUiState(
                            overview = personal,
                            playOwnedProductIds = setOf("personal_monthly"),
                            loading = false,
                        ),
                    overview = free,
                    subscriptionReconciliation = true,
                    purchaseConfirmation = false,
                    confirmationTriggered = false,
                    confirmationAttempt = Int.MAX_VALUE,
                ),
            )

        assertEquals(free, decision.state.overview)
        assertFalse(decision.state.refreshing)
        assertEquals(
            "Google Play still reports Personal as owned, but access has not synchronized yet. Retry shortly.",
            decision.state.message,
        )
        assertEquals(null, decision.retryDelayMillis)
    }

    @Test
    fun `exhausted subscription synchronization stops progress and exposes retry state`() {
        val free = overview("free")
        val decision =
            BillingRefreshPresentationPolicy.success(
                BillingRefreshPresentationInput(
                    current =
                        BillingUiState(
                            overview = free,
                            playOwnedProductIds = setOf("personal_monthly"),
                            purchaseProgress =
                                BillingPurchaseProgress(
                                    productId = "personal_monthly",
                                    productType = PlayProductType.SUBSCRIPTION,
                                    stage = BillingPurchaseStage.CONFIRMING_ACCESS,
                                ),
                            loading = false,
                        ),
                    overview = free,
                    subscriptionReconciliation = true,
                    purchaseConfirmation = true,
                    confirmationTriggered = false,
                    confirmationAttempt = Int.MAX_VALUE,
                ),
            )

        assertEquals(null, decision.state.purchaseProgress)
        assertFalse(decision.state.refreshing)
        assertEquals(setOf("personal_monthly"), decision.state.playOwnershipSyncPendingIds)
        assertEquals(null, decision.retryDelayMillis)
    }

    @Test
    fun `deferred credit delivery remains recoverable without marking Personal synchronization pending`() {
        val personal = overview("personal", provider = "google_play")
        val decision =
            BillingRefreshPresentationPolicy.success(
                BillingRefreshPresentationInput(
                    current =
                        BillingUiState(
                            overview = personal,
                            purchaseProgress =
                                BillingPurchaseProgress(
                                    productId = "ai_credits_500",
                                    productType = PlayProductType.ONE_TIME,
                                    stage = BillingPurchaseStage.CONFIRMING_ACCESS,
                                ),
                            loading = false,
                        ),
                    overview = personal,
                    subscriptionReconciliation = false,
                    purchaseConfirmation = false,
                    confirmationTriggered = false,
                    confirmationAttempt = Int.MAX_VALUE,
                    purchaseRecovery =
                        PlayPurchaseRecoveryResult(
                            recognizedProductIds = setOf("ai_credits_500"),
                            stagedProductIds = setOf("ai_credits_500"),
                        ),
                ),
            )

        assertEquals(BillingPurchaseStage.CONFIRMING_ACCESS, decision.state.purchaseProgress?.stage)
        assertTrue(decision.state.playOwnershipSyncPendingIds.isEmpty())
        assertFalse(decision.state.refreshing)
        assertEquals(null, decision.retryDelayMillis)
    }

    @Test
    fun `ready personal overview clears subscription progress from any refresh path`() {
        val personal = overview("personal", provider = "google_play")
        val decision =
            BillingRefreshPresentationPolicy.success(
                BillingRefreshPresentationInput(
                    current =
                        BillingUiState(
                            overview = overview("free"),
                            purchaseProgress =
                                BillingPurchaseProgress(
                                    productId = "personal_monthly",
                                    productType = PlayProductType.SUBSCRIPTION,
                                    stage = BillingPurchaseStage.CONFIRMING_ACCESS,
                                ),
                            loading = false,
                        ),
                    overview = personal,
                    subscriptionReconciliation = true,
                    purchaseConfirmation = false,
                    confirmationTriggered = false,
                    confirmationAttempt = 2,
                ),
            )

        assertEquals(personal, decision.state.overview)
        assertEquals(null, decision.state.purchaseProgress)
        assertFalse(decision.state.refreshing)
        assertEquals(null, decision.state.message)
    }

    @Test
    fun `google play personal period gap requires reconciliation`() {
        val current = overview("personal", provider = "google_play")
        val incomplete = overview("personal", provider = "google_play", includedPeriodReady = false)

        assertTrue(BillingSubscriptionTransitionPolicy.requiresPlayReconciliation(current, incomplete))
        assertFalse(BillingSubscriptionTransitionPolicy.requiresPlayReconciliation(current, current))
    }

    @Test
    fun `stale pending event cannot replace delivered purchase progress`() =
        runTest(dispatcher) {
            val personal = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(personal)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(personal))
            runCurrent()

            assertTrue(viewModel.beginPurchase("ai_credits_500"))
            val confirmationRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = confirmationRefresh
            playBilling.events.emit(PlayPurchaseEvent.Delivered("ai_credits_500"))
            runCurrent()
            playBilling.events.emit(PlayPurchaseEvent.Pending("ai_credits_500"))
            runCurrent()

            assertEquals(
                BillingPurchaseStage.CONFIRMING_ACCESS,
                viewModel.state.value.purchaseProgress
                    ?.stage,
            )
            assertEquals(null, viewModel.state.value.message)

            confirmationRefresh.complete(Outcome.Success(personal))
            runCurrent()
            assertEquals(null, viewModel.state.value.purchaseProgress)
        }

    @Test
    fun `delivered credit pack becomes purchasable after Play confirms backend consumption`() =
        runTest(dispatcher) {
            val personal = overview("personal", provider = "google_play")
            val repository = FakeBillingRepository(personal)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            val creditOffer = creditOffer()
            playBilling.offers.value = listOf(creditOffer)
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(personal))
            runCurrent()

            assertTrue(viewModel.beginPurchase(creditOffer.productId))
            val deliveredOverview = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = deliveredOverview
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(recognizedProductIds = setOf(creditOffer.productId))
            playBilling.events.emit(PlayPurchaseEvent.Delivered(creditOffer.productId))
            runCurrent()

            deliveredOverview.complete(Outcome.Success(personal))
            runCurrent()
            assertEquals(setOf(creditOffer.productId), viewModel.state.value.playFinalizingConsumableProductIds)
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.canPurchase(creditOffer))

            advanceTimeBy(2_000L)
            runCurrent()
            assertEquals(setOf(creditOffer.productId), viewModel.state.value.playFinalizingConsumableProductIds)

            playBilling.recoveryResult = PlayPurchaseRecoveryResult()
            advanceTimeBy(3_000L)
            runCurrent()

            assertTrue(
                viewModel.state.value
                    .playFinalizingConsumableProductIds
                    .isEmpty(),
            )
            assertTrue(
                viewModel.state.value
                    .playOwnedProductIds
                    .isEmpty(),
            )
            assertTrue(viewModel.canPurchase(creditOffer))
        }

    @Test
    fun `consumable finalization retains ownership when Play query is unavailable`() {
        val productId = "ai_credits_500"
        val completed =
            CompletedConsumableFinalizationPolicy.completedProductIds(
                finalizingProductIds = setOf(productId),
                recovery = PlayPurchaseRecoveryResult(unavailableMessage = "Play unavailable"),
            )

        assertTrue(completed.isEmpty())
        assertEquals(2_000L, CompletedConsumableFinalizationPolicy.delayForAttempt(0))
        assertEquals(30_000L, CompletedConsumableFinalizationPolicy.delayForAttempt(100))
    }

    @Test
    fun `owned consumable recovery restores finalizing state after process recreation`() {
        val productId = "ai_credits_500"
        val restored =
            BillingPlayOwnershipPolicy.completedConsumableRecovery(
                current = BillingUiState(),
                purchaseRecovery = PlayPurchaseRecoveryResult(recognizedProductIds = setOf(productId)),
                oneTimeProductIds = setOf(productId),
            )

        assertEquals(setOf(productId), restored.playOwnedProductIds)
        assertEquals(setOf(productId), restored.playFinalizingConsumableProductIds)

        val completed =
            BillingPlayOwnershipPolicy.completedConsumableRecovery(
                current = restored,
                purchaseRecovery = PlayPurchaseRecoveryResult(),
                oneTimeProductIds = setOf(productId),
            )

        assertTrue(completed.playOwnedProductIds.isEmpty())
        assertTrue(completed.playFinalizingConsumableProductIds.isEmpty())
    }

    @Test
    fun `test authorization failure stops automatic delivery retries and presents one stable message`() =
        runTest(dispatcher) {
            val authorizationMessage = "Review purchase authorization is required."
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()

            assertTrue(viewModel.beginPurchase("personal_monthly"))
            playBilling.events.emit(PlayPurchaseEvent.DeliveryDeferred("personal_monthly"))
            runCurrent()
            playBilling.events.emit(
                PlayPurchaseEvent.TestPurchaseAuthorizationRequired(
                    productId = "personal_monthly",
                    message = authorizationMessage,
                ),
            )
            runCurrent()

            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.state.value.refreshing)
            assertEquals(
                authorizationMessage,
                viewModel.state.value.message,
            )
            val recoveryCount = playBilling.recoveryModes.size
            advanceTimeBy(180_000L)
            runCurrent()
            assertEquals(recoveryCount, playBilling.recoveryModes.size)
            assertEquals(
                authorizationMessage,
                viewModel.state.value.message,
            )

            repository.nextRefresh = CompletableDeferred(Outcome.Success(free))
            viewModel.refresh()
            runCurrent()

            assertTrue(playBilling.recoveryModes.size > recoveryCount)
            assertEquals(
                authorizationMessage,
                viewModel.state.value.message,
            )
            assertFalse(viewModel.canPurchase(subscriptionOffer()))
            playBilling.events.emit(PlayPurchaseEvent.Voided("personal_monthly"))
            runCurrent()
            assertTrue(
                viewModel.state.value.playAuthorizationBlockedProductIds
                    .isEmpty(),
            )
        }

    @Test
    fun `background purchase recovery refreshes without inventing purchase progress`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(subscriptionOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()

            val recoveryRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = recoveryRefresh
            playBilling.events.emit(PlayPurchaseEvent.Delivered("personal_monthly"))
            runCurrent()

            assertEquals(null, viewModel.state.value.purchaseProgress)

            recoveryRefresh.complete(Outcome.Success(overview("personal", provider = "google_play")))
            runCurrent()

            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `refresh reconnects Google Play after an unavailable state`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            val initialRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = initialRefresh
            val playBilling = FakePlayBillingManager()
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            initialRefresh.complete(Outcome.Success(free))
            runCurrent()

            playBilling.state.value = PlayStoreState.Unavailable("Google Play is unavailable.")
            val retryRefresh = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = retryRefresh
            viewModel.refresh()
            runCurrent()

            assertEquals(2, playBilling.connectCalls)
            assertEquals(PlayStoreState.Ready, viewModel.state.value.playState)

            retryRefresh.complete(Outcome.Success(free))
            runCurrent()
            assertFalse(viewModel.state.value.refreshing)
        }

    @Test
    fun `explicit refresh replaces localized prices once and recovers purchases only once`() =
        runTest(dispatcher) {
            val free = overview("free")
            val repository = FakeBillingRepository(free)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(free))
            val play = FakePlayBillingManager()
            play.offers.value = listOf(subscriptionOffer(), creditOffer())
            val model = viewModel(repository, play)
            runCurrent()
            assertEquals(0, play.catalogRefreshes)
            val before = play.recoveryModes.size
            val pending = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = pending
            play.nextOffers = listOf(subscriptionOffer().copy(formattedPrice = "5,99 €"), creditOffer().copy(formattedPrice = "4,99 €"))

            model.refresh()
            runCurrent()
            model.refresh()
            runCurrent()

            assertEquals(1, play.catalogRefreshes)
            assertEquals(before + 1, play.recoveryModes.size)
            val refreshed = model.state.value.offers
            assertEquals(listOf("5,99 €", "4,99 €"), refreshed.map { it.formattedPrice })
            assertFalse(model.beginPurchase("personal_monthly"))
            pending.complete(Outcome.Success(free))
            runCurrent()
            assertTrue(model.canPurchase(refreshed.first()))
            assertEquals(before + 1, play.recoveryModes.size)
        }

    private fun viewModel(
        repository: FakeBillingRepository,
        playBilling: FakePlayBillingManager = FakePlayBillingManager(),
        availability: AiAvailabilityRepository = allowedAiRegion(),
    ) = BillingViewModel(
        availability = availability,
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

    private fun overview(
        planCode: String,
        provider: String? = null,
        includedPeriodReady: Boolean = true,
    ) = BillingOverview(
        status =
            BillingStatus(
                productCode = "kanban_tasker",
                accountId = "test",
                planCode = planCode,
                subscriptionStatus = "active",
                provider = provider,
            ),
        aiCredits =
            if (provider == "google_play" && planCode in setOf("personal", "personal_monthly")) {
                BillingAiCredits(
                    aiEnabled = true,
                    monthlyIncludedAmount = 250,
                    monthlyIncludedRemaining = if (includedPeriodReady) 250 else 0,
                    totalRemaining = if (includedPeriodReady) 250 else 0,
                    currentPeriodIncludedGranted = if (includedPeriodReady) 250 else 0,
                    totalIncludedRemaining = if (includedPeriodReady) 250 else 0,
                    rolloverEnabled = true,
                    refreshesAt =
                        if (includedPeriodReady) {
                            InstantValue(Instant.parse("2026-09-01T00:00:00Z"))
                        } else {
                            null
                        },
                    nextIncludedGrantAt =
                        if (includedPeriodReady) {
                            InstantValue(Instant.parse("2026-09-01T00:00:00Z"))
                        } else {
                            null
                        },
                )
            } else {
                null
            },
    )

    private fun subscriptionOffer() =
        PlayStoreOffer(
            productId = "personal_monthly",
            productType = PlayProductType.SUBSCRIPTION,
            title = "Personal",
            description = "Personal",
            formattedPrice = "\$7.99",
        )

    @Test
    fun `authorization blocked consumable recovery stops finalizing and automatic retries`() =
        runTest(dispatcher) {
            val personal = overview("personal")
            val repository = FakeBillingRepository(personal)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    recognizedProductIds = setOf("ai_credits_500"),
                    stagedProductIds = setOf("ai_credits_500"),
                )
            playBilling.eventOnRecovery =
                PlayPurchaseEvent.TestPurchaseAuthorizationRequired("ai_credits_500", "Test authorization required.")
            val viewModel = viewModel(repository, playBilling)
            runCurrent()

            assertTrue(
                viewModel.state.value.playFinalizingConsumableProductIds
                    .isEmpty(),
            )
            assertFalse(viewModel.state.value.refreshing)
            assertEquals(null, viewModel.state.value.purchaseProgress)
            assertEquals("Test authorization required.", viewModel.state.value.message)
            val recoveryCount = playBilling.recoveryModes.size
            advanceTimeBy(180_000L)
            runCurrent()
            assertEquals(recoveryCount, playBilling.recoveryModes.size)
            assertTrue(playBilling.authorizationRetryModes.none { it })
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            playBilling.recoveryResult = PlayPurchaseRecoveryResult()
            playBilling.eventOnRecovery = PlayPurchaseEvent.Delivered("ai_credits_500")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            viewModel.refresh()
            runCurrent()
            assertTrue(playBilling.authorizationRetryModes.last())
            advanceTimeBy(3_000L)
            runCurrent()
            assertTrue(
                viewModel.state.value.playFinalizingConsumableProductIds
                    .isEmpty(),
            )
            assertFalse(
                viewModel.state.value.playOwnedProductIds
                    .contains("ai_credits_500"),
            )
        }

    @Test
    fun `cached authorization recovery without an event stays blocked without finalizing`() =
        runTest(dispatcher) {
            val personal = overview("personal")
            val repository = FakeBillingRepository(personal)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(
                    stagedProductIds = setOf("ai_credits_500"),
                    authorizationBlockedProductIds = setOf("ai_credits_500"),
                )
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            assertEquals(setOf("ai_credits_500"), viewModel.state.value.playAuthorizationBlockedProductIds)
            assertTrue(
                viewModel.state.value.playFinalizingConsumableProductIds
                    .isEmpty(),
            )
            assertFalse(viewModel.canPurchase(creditOffer()))
            assertTrue(
                viewModel.state.value.message
                    .orEmpty()
                    .contains("requires authorization"),
            )
            val count = playBilling.recoveryModes.size
            advanceTimeBy(180_000L)
            runCurrent()
            assertEquals(count, playBilling.recoveryModes.size)
        }

    @Test
    fun `foreground authorization event alone prevents a second purchase`() =
        runTest(dispatcher) {
            val personal = overview("personal")
            val repository = FakeBillingRepository(personal)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            assertTrue(viewModel.canPurchase(creditOffer()))

            playBilling.events.emit(
                PlayPurchaseEvent.TestPurchaseAuthorizationRequired("ai_credits_500", "Authorization required."),
            )
            runCurrent()
            assertFalse(viewModel.canPurchase(creditOffer()))
            assertFalse(viewModel.beginPurchase("ai_credits_500"))
            assertTrue(
                viewModel.state.value.playFinalizingConsumableProductIds
                    .isEmpty(),
            )
        }

    @Test
    fun `cached authorization block replaces an unrelated old message`() {
        val state =
            BillingPlayOwnershipPolicy.completedConsumableRecovery(
                current = BillingUiState(message = "Old network failure"),
                purchaseRecovery = PlayPurchaseRecoveryResult(authorizationBlockedProductIds = setOf("ai_credits_500")),
                oneTimeProductIds = setOf("ai_credits_500"),
            )
        assertTrue(state.message.orEmpty().contains("requires authorization"))
        assertTrue(state.message.orEmpty().contains("refresh billing"))
    }

    @Test
    fun `authorization recovery preserves the supplied provider explanation`() {
        val state =
            BillingPlayOwnershipPolicy.completedConsumableRecovery(
                current = BillingUiState(message = "Old network failure"),
                purchaseRecovery = PlayPurchaseRecoveryResult(authorizationBlockedProductIds = setOf("ai_credits_500")),
                oneTimeProductIds = setOf("ai_credits_500"),
                authorizationBlockedMessage = "Provider authorization explanation",
            )
        assertEquals("Provider authorization explanation", state.message)
    }

    @Test
    fun `transient explicit retry retains authorization block until delivery`() =
        runTest(dispatcher) {
            val personal = overview("personal")
            val repository = FakeBillingRepository(personal)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            playBilling.recoveryResult =
                PlayPurchaseRecoveryResult(authorizationBlockedProductIds = setOf("ai_credits_500"))
            val viewModel = viewModel(repository, playBilling)
            runCurrent()

            playBilling.recoveryResult = PlayPurchaseRecoveryResult()
            playBilling.eventOnRecovery = PlayPurchaseEvent.DeliveryDeferred("ai_credits_500")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            viewModel.refresh()
            runCurrent()
            assertEquals(setOf("ai_credits_500"), viewModel.state.value.playAuthorizationBlockedProductIds)
            assertFalse(viewModel.canPurchase(creditOffer()))
            assertTrue(
                viewModel.state.value.message
                    .orEmpty()
                    .contains("requires authorization"),
            )
            val count = playBilling.recoveryModes.size
            advanceTimeBy(180_000L)
            runCurrent()
            assertEquals(count, playBilling.recoveryModes.size)

            playBilling.eventOnRecovery = PlayPurchaseEvent.Delivered("ai_credits_500")
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            viewModel.refresh()
            runCurrent()
            advanceTimeBy(3_000L)
            runCurrent()
            assertTrue(
                viewModel.state.value.playAuthorizationBlockedProductIds
                    .isEmpty(),
            )
        }

    @Test
    fun `authorization event keeps an in flight refresh disabled until completion`() =
        runTest(dispatcher) {
            val personal = overview("personal")
            val repository = FakeBillingRepository(personal)
            val pending = CompletableDeferred<Outcome<BillingOverview>>()
            repository.nextRefresh = pending
            val playBilling = FakePlayBillingManager()
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            playBilling.events.emit(
                PlayPurchaseEvent.TestPurchaseAuthorizationRequired("ai_credits_500", "Authorization required."),
            )
            runCurrent()
            assertTrue(viewModel.state.value.refreshing)
            pending.complete(Outcome.Success(personal))
            runCurrent()
            assertFalse(viewModel.state.value.refreshing)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            viewModel.refresh()
            runCurrent()
            assertTrue(playBilling.authorizationRetryModes.last())
        }

    @Test
    fun `durable quarantine clears the authorization block and retains support guidance`() =
        runTest(dispatcher) {
            val personal = overview("personal")
            val repository = FakeBillingRepository(personal)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            val playBilling = FakePlayBillingManager()
            playBilling.offers.value = listOf(creditOffer())
            val viewModel = viewModel(repository, playBilling)
            runCurrent()
            playBilling.events.emit(
                PlayPurchaseEvent.TestPurchaseAuthorizationRequired("ai_credits_500", "Authorization required."),
            )
            runCurrent()
            playBilling.events.emit(PlayPurchaseEvent.NeedsSupport("ai_credits_500", "Contact support."))
            runCurrent()
            assertTrue(
                viewModel.state.value.playAuthorizationBlockedProductIds
                    .isEmpty(),
            )
            assertEquals("Contact support.", viewModel.state.value.message)
            repository.nextRefresh = CompletableDeferred(Outcome.Success(personal))
            viewModel.refresh()
            runCurrent()
            assertFalse(
                viewModel.state.value.message
                    .orEmpty()
                    .contains("Authorization required"),
            )
        }

    private fun creditOffer() =
        PlayStoreOffer(
            productId = "ai_credits_500",
            productType = PlayProductType.ONE_TIME,
            title = "500 AI Credits",
            description = "500 AI Credits",
            formattedPrice = "\$4.99",
        )
}

internal class FakeBillingRepository(
    initial: BillingOverview?,
) : BillingRepository {
    override val overview = MutableStateFlow<BillingOverview?>(initial)
    val refreshes = ArrayDeque<CompletableDeferred<Outcome<BillingOverview>>>()
    var refreshCallCount = 0
    val managementReturnUrls = mutableListOf<String>()
    var nextManagement = CompletableDeferred<Outcome<String?>>()

    var nextRefresh: CompletableDeferred<Outcome<BillingOverview>>
        get() = refreshes.first()
        set(value) {
            refreshes.add(value)
        }

    override suspend fun refresh(): Outcome<BillingOverview> {
        refreshCallCount += 1
        return refreshes.removeFirst().await().also { result ->
            if (result is Outcome.Success) overview.value = result.value
        }
    }

    override suspend fun playCatalog(): Outcome<GooglePlayCatalog> = error("Not used")

    override suspend fun purchaseContext(): Outcome<GooglePlayPurchaseContext> = error("Not used")

    override suspend fun verifyPurchase(
        token: String,
        productId: String,
        type: PlayProductType,
    ): Outcome<GooglePlayPurchaseResult> = error("Not used")

    override suspend fun managementUrl(returnUrl: String): Outcome<String?> {
        managementReturnUrls += returnUrl
        return nextManagement.await()
    }
}

internal class FakePlayBillingManager : PlayBillingManager {
    override val state = MutableStateFlow<PlayStoreState>(PlayStoreState.Ready)
    override val offers = MutableStateFlow<List<PlayStoreOffer>>(emptyList())
    override val events = MutableSharedFlow<PlayPurchaseEvent>(extraBufferCapacity = 8)
    var connectCalls = 0
    val recoveryModes = mutableListOf<Boolean>()
    val recoveryRefreshOverview = mutableListOf<Boolean>()
    val authorizationRetryModes = mutableListOf<Boolean>()
    var eventOnRecovery: PlayPurchaseEvent? = null
    var recoveryResult =
        PlayPurchaseRecoveryResult()

    var catalogRefreshes = 0
    var nextOffers: List<PlayStoreOffer>? = null

    override suspend fun connect(refreshOffers: Boolean) {
        connectCalls += 1
        if (refreshOffers) {
            catalogRefreshes += 1
            nextOffers?.let { offers.value = it }
        }
        state.value = PlayStoreState.Ready
    }

    override suspend fun recoverPurchases(
        reconcileAcknowledgedSubscriptions: Boolean,
        refreshOverview: Boolean,
        retryTestAuthorization: Boolean,
    ): PlayPurchaseRecoveryResult {
        recoveryModes += reconcileAcknowledgedSubscriptions
        recoveryRefreshOverview += refreshOverview
        authorizationRetryModes += retryTestAuthorization
        eventOnRecovery?.let {
            eventOnRecovery = null
            events.emit(it)
        }
        recoveryResult.unavailableMessage?.let { state.value = PlayStoreState.Unavailable(it) }
        return recoveryResult
    }

    override fun launch(
        activity: android.app.Activity,
        productId: String,
    ) = Unit
}
