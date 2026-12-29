package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.NOW
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.conversation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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

@OptIn(ExperimentalCoroutinesApi::class)
class KoraResponseReportTest {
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
    fun `report emits only the selected assistant reply from the current account`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val selected = AiConversationMessage(2, 10, "assistant", "Harmless response", NOW)
            val privatePrompt = AiConversationMessage(1, 10, "user", "Do not include my prompt", NOW)
            repository.loadResults.add(Outcome.Success(conversation(10, 1).copy(messages = listOf(privatePrompt, selected))))
            viewModel.open(10)
            advanceUntilIdle()
            val effect = backgroundScope.async { viewModel.effects.first() }
            runCurrent()
            viewModel.reportResponse(privatePrompt)
            runCurrent()
            assertFalse(effect.isCompleted)
            viewModel.reportResponse(selected)
            runCurrent()
            val report = (effect.await() as KoraUiEffect.ReportResponse).report
            assertEquals(1, report.accountId)
            assertEquals(2L, report.messageId)
            assertEquals("Harmless response", report.excerpt)
            assertFalse(report.feedbackMessage().contains("Do not include my prompt"))
            assertTrue(repository.sendCalls.isEmpty())
        }

    @Test
    fun `held report callback cannot cross account replacement`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val selected = AiConversationMessage(2, 10, "assistant", "Private response", NOW)
            repository.loadResults.add(Outcome.Success(conversation(10, 1).copy(messages = listOf(selected))))
            viewModel.open(10)
            advanceUntilIdle()
            val effect = backgroundScope.async { viewModel.effects.first() }
            runCurrent()
            repository.collectionOwner.value = CollectionOwner("test", 2, 2, 2)
            viewModel.reportResponse(selected)
            runCurrent()
            assertFalse(effect.isCompleted)
        }
}
