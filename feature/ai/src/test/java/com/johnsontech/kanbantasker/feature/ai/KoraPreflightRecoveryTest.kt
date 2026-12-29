package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.AiExchangeRecovery
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KoraPreflightRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeAiRepository
    private lateinit var savedState: SavedStateHandle
    private lateinit var viewModel: KoraConversationViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeAiRepository()
        savedState = SavedStateHandle()
        viewModel = createViewModel()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel() =
        KoraConversationViewModel(
            repository,
            FakeBillingRepository(),
            FakeWorkspaceRepository(1),
            FakeAiWorkspaceContextRepository(),
            savedState,
            FakeKoraTaskRepository(),
        )

    @Test
    fun `background snapshot before preflight recovers exact completed send without restoring sent draft`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            viewModel.open(10)
            advanceUntilIdle()
            val availability = CompletableDeferred<AiAvailability>()
            repository.availabilityBlock = { availability.await() }
            viewModel.updateDraft("Send before background")
            viewModel.send()
            // Model onSaveInstanceState before asynchronous preflight completes.
            val backgroundSnapshot = savedState.keys().associateWith { savedState.get<Any?>(it) }
            assertEquals("", backgroundSnapshot["kora.draft"])
            val originalId = backgroundSnapshot["kora.outgoing.id"] as String
            assertTrue(repository.sendCalls.isEmpty())
            availability.complete(AiAvailability(true, null, "test"))
            advanceUntilIdle()
            assertEquals(originalId, repository.sendCalls.single().clientMessageId)
            val committed = (KoraViewModelTest.successfulSend(10) as Outcome.Success).value
            repository.recovery =
                Outcome.Success(
                    AiExchangeRecovery(
                        "completed",
                        null,
                        committed.copy(userMessage = committed.userMessage.copy(clientMessageId = originalId)),
                    ),
                )
            savedState = SavedStateHandle(backgroundSnapshot)
            viewModel = createViewModel()
            advanceUntilIdle()
            assertEquals("", viewModel.state.value.draft)
            assertEquals(1, repository.sendCalls.size)
            viewModel.retry()
            advanceUntilIdle()
            assertNull(viewModel.state.value.pendingOutgoing)
            assertEquals("", viewModel.state.value.draft)
            assertEquals(1, repository.sendCalls.size)
        }

    @Test
    fun `unknown new conversation after restart requires history review without creating or resending`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val availability = CompletableDeferred<AiAvailability>()
            repository.availabilityBlock = { availability.await() }
            viewModel.updateDraft("New conversation before background")
            viewModel.send()
            val backgroundSnapshot = savedState.keys().associateWith { savedState.get<Any?>(it) }
            availability.complete(AiAvailability(true, null, "test"))
            advanceUntilIdle()
            assertEquals(1, repository.createCalls)
            assertEquals(1, repository.sendCalls.size)
            savedState = SavedStateHandle(backgroundSnapshot)
            viewModel = createViewModel()
            advanceUntilIdle()
            assertEquals(
                KoraOutgoingStatus.NEEDS_REVIEW,
                viewModel.state.value.pendingOutgoing
                    ?.status,
            )
            assertEquals("", viewModel.state.value.draft)
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(1, repository.createCalls)
            assertEquals(1, repository.sendCalls.size)
        }

    @Test
    fun `changed draft retires the obsolete preflight recovery without sending`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val availability = CompletableDeferred<AiAvailability>()
            repository.availabilityBlock = { availability.await() }
            viewModel.updateDraft("Original request")
            viewModel.send()
            viewModel.updateDraft("Keep the newer draft")
            availability.complete(AiAvailability(true, null, "test"))
            advanceUntilIdle()
            assertEquals("Keep the newer draft", savedState.get<String>("kora.draft"))
            assertNull(savedState.get<String>("kora.outgoing.id"))
            assertTrue(repository.sendCalls.isEmpty())
        }

    @Test
    fun `preflight denial restores saved draft without a pending outgoing request`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.region = AiAvailability(false, "ai_region_unverified", "test")
            viewModel.updateDraft("Keep rejected draft")
            viewModel.send()
            advanceUntilIdle()
            assertEquals("Keep rejected draft", savedState.get<String>("kora.draft"))
            assertNull(savedState.get<String>("kora.outgoing.id"))
            assertTrue(repository.sendCalls.isEmpty())
        }
}
