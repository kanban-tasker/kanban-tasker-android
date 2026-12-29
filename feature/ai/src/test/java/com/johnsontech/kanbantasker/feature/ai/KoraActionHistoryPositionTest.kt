package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.NOW
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.action
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.conversation
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.successfulSend
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KoraActionHistoryPositionTest {
    @Test
    fun `post-send action refresh keeps newest reply despite an old layout observation`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            try {
                val repository = FakeAiRepository()
                val viewModel =
                    KoraConversationViewModel(
                        repository,
                        FakeBillingRepository(),
                        FakeWorkspaceRepository(1),
                        FakeAiWorkspaceContextRepository(),
                        SavedStateHandle(),
                        FakeKoraTaskRepository(),
                    )
                advanceUntilIdle()
                val actionResult = CompletableDeferred<Outcome<AiConversationAction>>()
                repository.actionBlock = { actionResult.await() }
                val detail =
                    conversation(10, 1, boardId = 5).copy(
                        messages =
                            listOf(
                                AiConversationMessage(1, 10, "user", "request", NOW),
                                AiConversationMessage(2, 10, "assistant", "new reply", NOW, actions = listOf(action(101))),
                            ),
                    )
                repository.sendResults.add(successfulSend(10, detail))
                viewModel.selectBoard(5)
                viewModel.updateDraft("Create the disposable task")
                viewModel.send()
                advanceUntilIdle()
                viewModel.observeMessageViewport(KoraHistoryViewport(1, 0, viewModel.state.value.messageReaderGeneration))
                actionResult.complete(Outcome.Success(action(101, status = "applied")))
                advanceUntilIdle()

                assertNull(repository.messageWindowCalls.last().anchorMessageId)
                val messageIds =
                    viewModel.state.value.current
                        ?.messages
                        ?.map { it.id }
                assertEquals(listOf(1L, 2L), messageIds)
                assertFalse(viewModel.state.value.messageHasNewer)
                assertEquals(listOf(101L), repository.executedActionIds)
            } finally {
                Dispatchers.resetMain()
            }
        }
}
