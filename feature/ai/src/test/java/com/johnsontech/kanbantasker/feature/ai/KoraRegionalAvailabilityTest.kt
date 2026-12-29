package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AiAvailability
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KoraRegionalAvailabilityTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeAiRepository
    private lateinit var viewModel: KoraConversationViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeAiRepository()
        viewModel =
            KoraConversationViewModel(
                repository,
                FakeBillingRepository(),
                FakeWorkspaceRepository(1),
                FakeAiWorkspaceContextRepository(),
                SavedStateHandle(),
                FakeKoraTaskRepository(),
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `regional denial preserves draft without quote or send and later recovery allows send`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.region = AiAvailability(false, "ai_region_unsupported", "test")
            viewModel.updateDraft("Keep this local draft")
            viewModel.send()
            advanceUntilIdle()
            assertEquals("Keep this local draft", viewModel.state.value.draft)
            assertTrue(repository.quoteCalls.isEmpty())
            assertTrue(repository.sendCalls.isEmpty())
            repository.region = AiAvailability(true, null, "test")
            viewModel.send()
            advanceUntilIdle()
            assertEquals("Keep this local draft", repository.sendCalls.single().content)
        }

    @Test
    fun `older network availability cannot replace a newer denial or discard the draft`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val first = CompletableDeferred<AiAvailability>()
            val second = CompletableDeferred<AiAvailability>()
            var calls = 0
            repository.availabilityBlock = { if (calls++ == 0) first.await() else second.await() }
            viewModel.updateDraft("Keep across network changes")
            viewModel.refreshAvailability()
            runCurrent()
            viewModel.refreshAvailability()
            runCurrent()

            val denied = AiAvailability(false, "ai_region_unsupported", "test")
            second.complete(denied)
            runCurrent()
            first.complete(AiAvailability(true, null, "test"))
            advanceUntilIdle()

            assertEquals(denied, viewModel.state.value.regionalAvailability)
            assertEquals("Keep across network changes", viewModel.state.value.draft)
            assertTrue(repository.quoteCalls.isEmpty())
            assertTrue(repository.sendCalls.isEmpty())
        }

    @Test
    fun `send preflight denial is not replaced by an earlier background check`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val pendingRefresh = CompletableDeferred<AiAvailability>()
            val denied = AiAvailability(false, "ai_region_unverified", "test")
            var calls = 0
            repository.availabilityBlock = { if (calls++ == 0) pendingRefresh.await() else denied }
            viewModel.updateDraft("Keep after preflight")
            viewModel.refreshAvailability()
            runCurrent()
            viewModel.send()
            runCurrent()
            pendingRefresh.complete(AiAvailability(true, null, "test"))
            advanceUntilIdle()

            assertEquals(denied, viewModel.state.value.regionalAvailability)
            assertEquals("Keep after preflight", viewModel.state.value.draft)
            assertTrue(repository.quoteCalls.isEmpty())
            assertTrue(repository.sendCalls.isEmpty())
        }

    @Test
    fun `server regional rejection restores draft without retaining uncertain send`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.sendResults.add(Outcome.Failure(AppError.Access("Kora unavailable", "ai_region_check_unavailable")))
            viewModel.updateDraft("Preserve after denial")
            viewModel.send()
            advanceUntilIdle()
            assertEquals("Preserve after denial", viewModel.state.value.draft)
            assertNull(viewModel.state.value.pendingOutgoing)
        }
}
