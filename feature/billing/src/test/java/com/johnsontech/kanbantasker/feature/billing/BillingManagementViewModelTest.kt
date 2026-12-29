@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BillingAiCredits
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BillingManagementViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `portal uses approved web return and suppresses duplicate taps and unconsumed launches`() =
        runTest(dispatcher) {
            val (repository, model) = fixture()
            runCurrent()
            model.requestManagement()
            model.requestManagement()
            assertTrue(model.state.value.managementOpening)
            runCurrent()
            assertEquals(listOf("https://staging.kanbantasker.app/account?billing_portal=return"), repository.managementReturnUrls)
            repository.nextManagement.complete(Outcome.Success("https://billing.stripe.com/p/session/test"))
            runCurrent()
            assertFalse(model.state.value.managementOpening)
            assertEquals("https://billing.stripe.com/p/session/test", model.state.value.managementUrl)
            model.requestManagement()
            runCurrent()
            assertEquals(1, repository.managementReturnUrls.size)
            assertEquals(1, repository.refreshCallCount)
            model.consumeManagementUrl()
            assertNull(model.state.value.managementUrl)
        }

    @Test
    fun `failure is scoped to management and a manual retry clears it`() =
        runTest(dispatcher) {
            val (repository, model) = fixture()
            runCurrent()
            val initial = model.state.value.overview
            model.requestManagement()
            runCurrent()
            repository.nextManagement.complete(Outcome.Failure(AppError.Network("Cannot reach billing. Try again.")))
            runCurrent()
            assertEquals("Cannot reach billing. Try again.", model.state.value.managementError)
            assertNull(model.state.value.message)
            assertNull(model.state.value.managementUrl)
            assertFalse(model.state.value.managementOpening)
            assertEquals(initial, model.state.value.overview)
            repository.nextManagement = CompletableDeferred(Outcome.Success("https://billing.stripe.com/p/session/test"))
            model.requestManagement()
            assertNull(model.state.value.managementError)
            runCurrent()
            assertEquals(2, repository.managementReturnUrls.size)
            assertNull(model.state.value.managementError)
        }

    @Test
    fun `missing portal reports an actionable error without opening a browser`() =
        runTest(dispatcher) {
            val (repository, model) = fixture()
            repository.nextManagement.complete(Outcome.Success(null))
            runCurrent()
            model.requestManagement()
            runCurrent()
            assertNull(model.state.value.managementUrl)
            assertFalse(model.state.value.managementOpening)
            assertTrue(
                model.state.value.managementError!!
                    .contains("Refresh billing"),
            )
        }

    @Test
    fun `store management still bypasses portal creation`() =
        runTest(dispatcher) {
            val (repository, model) = fixture(provider = "google_play")
            runCurrent()
            model.requestManagement()
            runCurrent()
            assertEquals("https://play.google.com/store/account/subscriptions?package=test", model.state.value.managementUrl)
            assertTrue(repository.managementReturnUrls.isEmpty())
        }

    private fun fixture(provider: String = "stripe"): Pair<FakeBillingRepository, BillingViewModel> {
        val overview =
            BillingOverview(
                status = BillingStatus("kanban_tasker", "test", "personal", "active", provider = provider),
                aiCredits = BillingAiCredits(monthlyIncludedAmount = 250, currentPeriodIncludedGranted = 250, rolloverEnabled = true),
            )
        val repository = FakeBillingRepository(overview)
        repository.nextRefresh = CompletableDeferred(Outcome.Success(overview))
        val environment =
            EnvironmentConfig("staging", "https://api.example.test/", "https://staging.kanbantasker.app/", "test", "test", false)
        return repository to BillingViewModel(repository, FakePlayBillingManager(), environment, allowedAiRegion())
    }
}
