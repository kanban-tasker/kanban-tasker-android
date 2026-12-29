package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.domain.AiWorkspaceContextRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.BoardCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.AiChatContextMessage
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiConversationPageQuery
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.AiExchangeRecovery
import com.johnsontech.kanbantasker.core.model.AiHistoryPage
import com.johnsontech.kanbantasker.core.model.AiMessagePageQuery
import com.johnsontech.kanbantasker.core.model.AiMessageSendRequest
import com.johnsontech.kanbantasker.core.model.AiUsageQuote
import com.johnsontech.kanbantasker.core.model.AiUsageQuoteRequest
import com.johnsontech.kanbantasker.core.model.AiWorkspaceContext
import com.johnsontech.kanbantasker.core.model.BillingAiCredits
import com.johnsontech.kanbantasker.core.model.BillingEntitlements
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BillingStatus
import com.johnsontech.kanbantasker.core.model.Board
import com.johnsontech.kanbantasker.core.model.BoardCatalogItem
import com.johnsontech.kanbantasker.core.model.BoardCatalogPage
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.GooglePlayCatalog
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseContext
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseResult
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.model.WorkspaceExportDownloadLink
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class KoraViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeAiRepository
    private lateinit var contexts: FakeAiWorkspaceContextRepository
    private lateinit var workspaces: FakeWorkspaceRepository
    private lateinit var savedState: SavedStateHandle
    private lateinit var viewModel: KoraConversationViewModel
    private lateinit var tasks: FakeKoraTaskRepository

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeAiRepository()
        contexts = FakeAiWorkspaceContextRepository()
        workspaces = FakeWorkspaceRepository(1)
        savedState = SavedStateHandle()
        tasks = FakeKoraTaskRepository()
        viewModel = createViewModel()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun serverOverview(
        workspace: Boolean = true,
        assistant: JsonPrimitive = JsonPrimitive(true),
    ) = BillingOverview(
        billingEnabled = false,
        status = BillingStatus("boards", "account", null, "disabled"),
        entitlements =
            BillingEntitlements(
                "boards",
                "account",
                null,
                "disabled",
                mapOf("workspace_access" to JsonPrimitive(workspace), "ai_assistant" to assistant),
            ),
    )

    @Test
    fun explicitUnmeteredAccessSendsBoardContextWithoutEstimatesOrCreditReservations() =
        runTest(dispatcher) {
            viewModel = createViewModel(FakeBillingRepository(initial = serverOverview()))
            advanceUntilIdle()
            assertTrue(viewModel.state.value.aiEnabled)
            viewModel.selectBoard(5)
            viewModel.updateDraft("Summarize")
            viewModel.estimate()
            advanceUntilIdle()
            viewModel.send()
            advanceUntilIdle()

            assertTrue(repository.quoteCalls.isEmpty())
            val sent = repository.sendCalls.single()
            assertEquals(5, sent.boardId)
            assertTrue(sent.contextMessages.single().content.contains("limited to board id 5"))
            assertTrue(viewModel.state.value.aiEnabled)
            assertEquals(0, viewModel.state.value.pendingReservedCredits)
            assertNull(viewModel.state.value.displayedCredits)
        }

    @Test
    fun serverAccessRequiresExplicitFlagsAndNeverInfersUnmeteredFromMissingBalance() =
        runTest(dispatcher) {
            val snapshots =
                listOf(
                    serverOverview(workspace = false),
                    serverOverview(assistant = JsonPrimitive(false)),
                    serverOverview(assistant = JsonPrimitive("true")),
                    serverOverview().copy(billingEnabled = true),
                    serverOverview().copy(status = null),
                    serverOverview().copy(entitlements = null),
                    BillingOverview(billingEnabled = true, entitlements = serverOverview().entitlements),
                )
            for (snapshot in snapshots) {
                val model = createViewModel(FakeBillingRepository(initial = snapshot))
                advanceUntilIdle()
                assertFalse(model.state.value.aiEnabled)
                model.updateDraft("Do not send")
                model.send()
                advanceUntilIdle()
            }
            assertTrue(repository.sendCalls.isEmpty())
            assertTrue(repository.quoteCalls.isEmpty())
        }

    @Test
    fun `selected board is quoted sent and locked to the conversation`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            viewModel.selectBoard(5)
            viewModel.updateDraft("Summarize this board")

            viewModel.estimate()
            advanceUntilIdle()
            viewModel.send()
            advanceUntilIdle()

            assertEquals(1, repository.quoteCalls.size)
            assertEquals(5, repository.quoteCalls.single().boardId)
            assertTrue(
                repository.quoteCalls
                    .single()
                    .messages
                    .first()
                    .content
                    .contains("limited to board id 5"),
            )
            assertEquals(5, repository.sendCalls.single().boardId)
            assertEquals(5, repository.createBoardIds.single())
            assertTrue(
                repository.sendCalls
                    .single()
                    .contextMessages
                    .single()
                    .content
                    .contains("limited to board id 5"),
            )
            assertTrue(viewModel.state.value.boardContextLocked)

            viewModel.selectBoard(6)

            assertEquals(5, viewModel.state.value.selectedBoardId)
        }

    @Test
    fun `changing the draft invalidates the quote and send obtains a fresh quote`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            viewModel.updateDraft("First request")
            viewModel.estimate()
            advanceUntilIdle()
            val firstKey = viewModel.state.value.quoteKey

            viewModel.updateDraft("Second request")
            viewModel.send()
            advanceUntilIdle()

            assertEquals(2, repository.quoteCalls.size)
            assertTrue(firstKey != null)
            assertTrue(
                repository.quoteCalls
                    .last()
                    .messages
                    .last()
                    .content
                    .contains("Second request"),
            )
            assertEquals("Second request", repository.sendCalls.single().content)
        }

    @Test
    fun `credit shortfall blocks sending and retains the draft`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.quoteResults.add(quote(estimated = 9, available = 4, allowed = false))
            viewModel.updateDraft("Do not lose this")

            viewModel.send()
            advanceUntilIdle()

            assertEquals(0, repository.createCalls)
            assertTrue(repository.sendCalls.isEmpty())
            assertEquals("Do not lose this", viewModel.state.value.draft)
            assertEquals(
                5,
                viewModel.state.value.usageQuote
                    ?.insufficientQuantity,
            )
            assertFalse(viewModel.state.value.sending)
        }

    @Test
    fun `authorized outgoing message is visible before assistant response`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val response = CompletableDeferred<Outcome<SendAiMessageResult>>()
            repository.sendBlock = { response.await() }
            viewModel.updateDraft("Show this immediately")

            viewModel.send()
            runCurrent()

            assertEquals(
                "Show this immediately",
                viewModel.state.value.pendingOutgoing
                    ?.content,
            )
            assertEquals(
                KoraOutgoingStatus.SENDING,
                viewModel.state.value.pendingOutgoing
                    ?.status,
            )
            assertEquals("", viewModel.state.value.draft)
            assertTrue(viewModel.state.value.sending)
            assertNull(viewModel.state.value.usageQuote)
            assertEquals(3, viewModel.state.value.pendingReservedCredits)
            assertEquals(97, viewModel.state.value.displayedCredits)

            response.complete(successfulSend(10))
            advanceUntilIdle()

            assertNull(viewModel.state.value.pendingOutgoing)
            assertFalse(viewModel.state.value.sending)
            assertEquals(0, viewModel.state.value.pendingReservedCredits)
        }

    @Test
    fun `send authorization is quiet until the outgoing message is accepted`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val quoteResult = CompletableDeferred<Outcome<AiUsageQuote>>()
            val sendResult = CompletableDeferred<Outcome<SendAiMessageResult>>()
            repository.quoteBlock = { quoteResult.await() }
            repository.sendBlock = { sendResult.await() }
            viewModel.updateDraft("Authorize before publishing")

            viewModel.send()
            runCurrent()

            assertEquals(KoraQuotePurpose.SendAuthorization, viewModel.state.value.quotePurpose)
            assertFalse(viewModel.state.value.sending)
            assertNull(viewModel.state.value.pendingOutgoing)
            assertEquals("Authorize before publishing", viewModel.state.value.draft)

            quoteResult.complete(quote())
            runCurrent()

            assertNull(viewModel.state.value.quotePurpose)
            assertTrue(viewModel.state.value.sending)
            assertEquals(
                "Authorize before publishing",
                viewModel.state.value.pendingOutgoing
                    ?.content,
            )

            sendResult.complete(successfulSend(10))
            advanceUntilIdle()
        }

    @Test
    fun `explicit estimate reports its purpose and retains the draft`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val quoteResult = CompletableDeferred<Outcome<AiUsageQuote>>()
            repository.quoteBlock = { quoteResult.await() }
            viewModel.updateDraft("Estimate only")

            viewModel.estimate()
            runCurrent()

            assertEquals(KoraQuotePurpose.Estimate, viewModel.state.value.quotePurpose)
            assertFalse(viewModel.state.value.sending)
            assertEquals("Estimate only", viewModel.state.value.draft)

            quoteResult.complete(quote())
            advanceUntilIdle()

            assertNull(viewModel.state.value.quotePurpose)
            assertEquals("Estimate only", viewModel.state.value.draft)
            assertEquals(
                3,
                viewModel.state.value.usageQuote
                    ?.estimatedQuantity,
            )
        }

    @Test
    fun `first successful send publishes the qualified conversation route identity`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val ready = async { viewModel.effects.first() }
            runCurrent()
            viewModel.updateDraft("Create a routed conversation")

            viewModel.send()
            advanceUntilIdle()

            assertEquals(KoraUiEffect.ConversationReady(10), ready.await())
        }

    @Test
    fun `quote failure blocks sending and remains retryable`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val error = AppError.Network("Quote unavailable")
            repository.quoteResults.add(Outcome.Failure(error))
            viewModel.updateDraft("Safe request")

            viewModel.send()
            advanceUntilIdle()

            assertTrue(repository.sendCalls.isEmpty())
            assertEquals(error, viewModel.state.value.error)
            assertTrue(viewModel.state.value.retryAvailable)
            assertEquals("Safe request", viewModel.state.value.draft)
        }

    @Test
    fun `retry resolves the original client message id without repeating an acknowledged send`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.sendResults.add(Outcome.Failure(AppError.Network("Timed out")))
            repository.sendResults.add(successfulSend(10))
            viewModel.updateDraft("Keep this request stable")

            viewModel.send()
            advanceUntilIdle()
            val originalId = repository.sendCalls.single().clientMessageId
            val committed = (successfulSend(10) as Outcome.Success).value
            repository.recovery =
                Outcome.Success(
                    AiExchangeRecovery(
                        "completed",
                        null,
                        committed.copy(userMessage = committed.userMessage.copy(clientMessageId = originalId)),
                    ),
                )
            assertEquals(
                KoraOutgoingStatus.FAILED,
                viewModel.state.value.pendingOutgoing
                    ?.status,
            )

            viewModel.retry()
            advanceUntilIdle()

            assertEquals(1, repository.createCalls)
            assertEquals(listOf(originalId), repository.sendCalls.map(SendCall::clientMessageId))
            assertEquals(listOf(originalId), repository.recoveryCalls)
            assertEquals(listOf("Keep this request stable"), repository.sendCalls.map(SendCall::content))
            assertFalse(viewModel.state.value.retryAvailable)
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `process restoration retains failed outgoing identity for explicit retry`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.sendResults.add(Outcome.Failure(AppError.Network("Timed out")))
            viewModel.updateDraft("Recover after restart")
            viewModel.send()
            advanceUntilIdle()
            val originalId = repository.sendCalls.single().clientMessageId

            repository.sendResults.add(successfulSend(10))
            viewModel = createViewModel()
            advanceUntilIdle()

            assertEquals(
                originalId,
                viewModel.state.value.pendingOutgoing
                    ?.clientMessageId,
            )
            assertEquals(
                KoraOutgoingStatus.FAILED,
                viewModel.state.value.pendingOutgoing
                    ?.status,
            )

            val committed = (successfulSend(10) as Outcome.Success).value
            repository.recovery =
                Outcome.Success(
                    AiExchangeRecovery(
                        "completed",
                        null,
                        committed.copy(userMessage = committed.userMessage.copy(clientMessageId = originalId)),
                    ),
                )
            viewModel.retry()
            advanceUntilIdle()

            assertEquals(listOf(originalId), repository.sendCalls.map(SendCall::clientMessageId))
            assertTrue(repository.recoveryCalls.all { it == originalId })
            assertNull(viewModel.state.value.pendingOutgoing)
        }

    @Test
    fun `new server retry checks exact exchange and preserves cooldown across recreation`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.sendResults.add(Outcome.Failure(AppError.Network("Timed out")))
            viewModel.updateDraft("One accepted request")
            viewModel.send()
            advanceUntilIdle()
            val identity = repository.sendCalls.single().clientMessageId
            repository.recovery = Outcome.Success(AiExchangeRecovery("commit_pending", 30_000, null))
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(listOf(identity), repository.recoveryCalls)
            assertEquals(1, repository.sendCalls.size)
            assertTrue(viewModel.state.value.error is AppError.RateLimited)
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(1, repository.recoveryCalls.size)
            viewModel = createViewModel()
            advanceUntilIdle()
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(1, repository.sendCalls.size)
            assertEquals(1, repository.recoveryCalls.size)
        }

    @Test
    fun `unknown execution outcome never repeats model on explicit retry`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.sendResults.add(Outcome.Failure(AppError.Network("Lost response")))
            viewModel.updateDraft("Do not repeat this")
            viewModel.send()
            advanceUntilIdle()
            repository.recovery = Outcome.Success(AiExchangeRecovery("execution_unknown", null, null))
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(1, repository.sendCalls.size)
            assertEquals("ai_exchange_requires_review", (viewModel.state.value.error as AppError.Conflict).code)
        }

    @Test
    fun `auto applied actions execute sequentially and refresh affected board state`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val pending = conversation(10, 1, boardId = 5, actions = listOf(action(101), action(102)))
            repository.sendResults.add(successfulSend(10, pending))
            repository.loadResults.add(Outcome.Success(conversation(10, 1, boardId = 5)))
            viewModel.selectBoard(5)
            viewModel.updateDraft("Apply the safe changes")

            viewModel.send()
            advanceUntilIdle()

            assertEquals(listOf(101L, 102L), repository.executedActionIds)
            assertEquals(listOf(1 to 5), contexts.refreshCalls)
            assertFalse(viewModel.state.value.applyingActions)
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `failed automatic action stops and retry resumes from authoritative pending state`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val initial = conversation(10, 1, boardId = 5, actions = listOf(action(101), action(102)))
            val remaining = conversation(10, 1, boardId = 5, actions = listOf(action(102)))
            repository.sendResults.add(successfulSend(10, initial))
            repository.actionResults.add(Outcome.Success(action(101, status = "applied")))
            repository.actionResults.add(Outcome.Failure(AppError.Network("Action failed")))
            repository.actionResults.add(Outcome.Success(action(102, status = "applied")))
            repository.loadResults.add(Outcome.Success(remaining))
            repository.loadResults.add(Outcome.Success(conversation(10, 1, boardId = 5)))
            viewModel.selectBoard(5)
            viewModel.updateDraft("Apply both")

            viewModel.send()
            advanceUntilIdle()
            assertEquals(listOf(101L, 102L), repository.executedActionIds)
            assertTrue(viewModel.state.value.retryAvailable)

            viewModel.retry()
            advanceUntilIdle()

            assertEquals(listOf(101L, 102L, 102L), repository.executedActionIds)
            assertEquals(listOf(1 to 5), contexts.refreshCalls)
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `opening a conversation resumes a pending automatic action after process recovery`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.loadResults.add(Outcome.Success(conversation(11, 1, boardId = 5, actions = listOf(action(101)))))
            repository.loadResults.add(Outcome.Success(conversation(11, 1, boardId = 5)))

            viewModel.open(11)
            advanceUntilIdle()

            assertEquals(listOf(101L), repository.executedActionIds)
            assertEquals(listOf(1 to 5), contexts.refreshCalls)
            assertFalse(viewModel.state.value.applyingActions)
        }

    @Test
    fun `copy and safe link requests are emitted as platform effects`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val copied = async { viewModel.effects.first() }
            runCurrent()
            viewModel.copyText("Assistant answer")
            assertEquals(KoraUiEffect.CopyText("Assistant answer"), copied.await())

            val opened = async { viewModel.effects.first() }
            runCurrent()
            viewModel.openLink("https://kanbantasker.app/help")
            assertEquals(KoraUiEffect.OpenUri("https://kanbantasker.app/help"), opened.await())
            assertFalse(KoraLinkPolicy.isSafe("javascript:alert(1)"))
        }

    @Test
    fun `task links only open inside the currently authorized conversation workspace`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.loadResults.add(Outcome.Success(taskConversation(boardHint = 999)))
            viewModel.open(10)
            advanceUntilIdle()
            val opened = async { viewModel.effects.first() }
            runCurrent()

            viewModel.openLink("/boards?workspaceId=2&taskId=61&boardId=5")
            assertEquals(
                AppError.Access("This task link is not available in the current workspace."),
                viewModel.state.value.error,
            )
            viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5&extra=1")
            runCurrent()
            assertFalse(opened.isCompleted)

            // A persisted board hint may be stale after a move; native routing resolves the task afresh.
            viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=999", 2)
            advanceUntilIdle()
            assertEquals(KoraUiEffect.OpenTask(1, 61, 5), opened.await())
            assertEquals(listOf(1 to 61), tasks.requests)
        }

    @Test
    fun `rejected task retry cannot resend an unrelated failed draft`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.loadResults.add(Outcome.Success(conversation(10, 1, boardId = 5)))
            viewModel.open(10)
            advanceUntilIdle()
            repository.quoteResults.add(Outcome.Failure(AppError.Network("Quote unavailable")))
            viewModel.updateDraft("Keep the failed draft")
            viewModel.send()
            advanceUntilIdle()
            val quoteCount = repository.quoteCalls.size

            viewModel.openLink("/boards?workspaceId=2&taskId=61&boardId=5")
            viewModel.retry()
            advanceUntilIdle()

            assertEquals(quoteCount, repository.quoteCalls.size)
            assertTrue(repository.sendCalls.isEmpty())
            assertEquals("Keep the failed draft", viewModel.state.value.draft)
            assertEquals(
                AppError.Access("This task link is not available in the current workspace."),
                viewModel.state.value.error,
            )
        }

    @Test
    fun `saved task links do not require AI or fresh board context`() =
        runTest(dispatcher) {
            contexts.boardOptionsError = AppError.Access("Context unavailable")
            viewModel = createViewModel(FakeBillingRepository(aiEnabled = false))
            advanceUntilIdle()
            repository.loadResults.add(Outcome.Success(taskConversation()))
            viewModel.open(10)
            advanceUntilIdle()
            assertFalse(viewModel.state.value.aiEnabled)
            assertFalse(viewModel.state.value.contextAvailable)
            val opened = async { viewModel.effects.first() }
            runCurrent()

            viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5", 2)
            runCurrent()

            assertTrue(opened.isCompleted)
            assertEquals(KoraUiEffect.OpenTask(1, 61, 5), opened.await())
            assertNull(viewModel.state.value.error)
            assertTrue(repository.quoteCalls.isEmpty())
        }

    @Test
    fun `old workspace quote cannot publish into the new workspace`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val oldQuote = CompletableDeferred<Outcome<AiUsageQuote>>()
            repository.quoteBlock = { request ->
                if (request.workspaceId == 1) oldQuote.await() else quote()
            }
            viewModel.updateDraft("Old workspace")
            viewModel.estimate()
            runCurrent()

            workspaces.selected.value = 2
            advanceUntilIdle()
            oldQuote.complete(quote(estimated = 99))
            advanceUntilIdle()

            assertEquals(2, viewModel.state.value.workspaceId)
            assertNull(viewModel.state.value.usageQuote)
        }

    @Test
    fun `new chat workspace selection preserves draft and clears context`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            viewModel.configureWorkspaceSelection(true)
            viewModel.selectBoard(5)
            viewModel.updateDraft("Keep this draft")
            viewModel.estimate()
            advanceUntilIdle()

            viewModel.openWorkspaceSelector()
            viewModel.selectWorkspace(2)
            advanceUntilIdle()

            assertEquals(2, viewModel.state.value.workspaceId)
            assertEquals("Workspace 2", viewModel.state.value.workspaceName)
            assertEquals("Keep this draft", viewModel.state.value.draft)
            assertNull(viewModel.state.value.selectedBoardId)
            assertNull(viewModel.state.value.usageQuote)
            assertNull(viewModel.state.value.quotePurpose)
            assertFalse(viewModel.state.value.workspaceSelectorVisible)
        }

    @Test
    fun `established conversation rejects workspace selection`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.loadResults.add(Outcome.Success(conversation(10, 1, boardId = 5)))
            viewModel.configureWorkspaceSelection(true)
            viewModel.open(10)
            advanceUntilIdle()

            viewModel.openWorkspaceSelector()
            viewModel.selectWorkspace(2)
            advanceUntilIdle()

            assertEquals(1, viewModel.state.value.workspaceId)
            assertEquals(
                10L,
                viewModel.state.value.current
                    ?.id,
            )
            assertFalse(viewModel.state.value.workspaceSelectorVisible)
        }

    @Test
    fun `missing task keeps chat open and retry only repeats that lookup`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.loadResults.add(Outcome.Success(taskConversation()))
            viewModel.open(10)
            advanceUntilIdle()
            tasks.lookup = { _, _ -> Outcome.Failure(AppError.NotFound("private resource details")) }
            val opened = async { viewModel.effects.first() }
            runCurrent()
            viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5", 2)
            advanceUntilIdle()
            assertEquals(
                "This task isn't available or you don't have access to it.",
                viewModel.state.value.error
                    ?.message,
            )
            assertFalse(viewModel.state.value.openingTask)
            assertFalse(opened.isCompleted)
            assertEquals(
                10L,
                viewModel.state.value.current
                    ?.id,
            )
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(listOf(1 to 61, 1 to 61), tasks.requests)
            assertTrue(repository.sendCalls.isEmpty())
            assertTrue(repository.quoteCalls.isEmpty())
            assertFalse(opened.isCompleted)
            opened.cancel()
        }

    @Test
    fun `guessed prose and wrong message cannot authorize a task lookup`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val real = taskConversation()
            repository.loadResults.add(Outcome.Success(real.copy(messages = real.messages.map { it.copy(actions = emptyList()) })))
            viewModel.open(10)
            advanceUntilIdle()
            viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5", 2)
            advanceUntilIdle()
            assertTrue(tasks.requests.isEmpty())
            repository.loadResults.add(Outcome.Success(real))
            viewModel.open(10)
            advanceUntilIdle()
            viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5", 88)
            assertTrue(tasks.requests.isEmpty())
        }

    @Test
    fun `task lookup is single flight and navigation is discarded after leaving chat`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.loadResults.add(Outcome.Success(taskConversation()))
            viewModel.open(10)
            advanceUntilIdle()
            val gate = CompletableDeferred<Outcome<KanbanTask>>()
            tasks.lookup = { _, _ -> gate.await() }
            val opened = async { viewModel.effects.first() }
            runCurrent()
            repeat(2) { viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5", 2) }
            runCurrent()
            assertTrue(viewModel.state.value.openingTask)
            assertEquals(listOf(1 to 61), tasks.requests)
            viewModel.cancelTaskNavigation()
            gate.complete(Outcome.Success(KanbanTask(id = 61, boardId = 5, title = "Actual task", category = "Open", workspaceId = 1)))
            advanceUntilIdle()
            assertFalse(opened.isCompleted)
            assertFalse(viewModel.state.value.openingTask)
            opened.cancel()
        }

    @Test
    fun `old lookup cannot navigate after workspace or conversation changes`() =
        runTest(dispatcher) {
            for (changeWorkspace in listOf(false, true)) {
                workspaces.selected.value = 1
                advanceUntilIdle()
                repository.loadResults.add(Outcome.Success(taskConversation()))
                viewModel.open(10)
                advanceUntilIdle()
                val gate = CompletableDeferred<Outcome<KanbanTask>>()
                tasks.lookup = { _, _ -> gate.await() }
                val opened = async { viewModel.effects.first() }
                runCurrent()
                viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5", 2)
                runCurrent()
                if (changeWorkspace) workspaces.selected.value = 2 else viewModel.newConversation()
                runCurrent()
                gate.complete(Outcome.Success(KanbanTask(id = 61, boardId = 5, title = "Actual task", category = "Open", workspaceId = 1)))
                advanceUntilIdle()
                assertFalse(opened.isCompleted)
                opened.cancel()
            }
        }

    private fun createViewModel(billing: BillingRepository = FakeBillingRepository()): KoraConversationViewModel =
        KoraConversationViewModel(repository, billing, workspaces, contexts, savedState, tasks)

    companion object {
        fun taskConversation(boardHint: Int = 5): AiConversationDetail =
            conversation(
                10,
                1,
                boardId = 5,
                actions =
                    listOf(
                        action(7, "applied").copy(
                            name = "search_tasks",
                            success = true,
                            resultContent = "Found 1 task.\n\n- [Actual task](/boards?workspaceId=1&taskId=61&boardId=$boardHint)",
                        ),
                    ),
            )

        val NOW = InstantValue(Instant.parse("2026-08-01T12:00:00Z"))

        fun summary(id: Long) = AiConversationSummary(id, 1, 5, "Conversation $id", NOW, NOW, NOW)

        fun conversation(
            id: Long,
            workspaceId: Int,
            boardId: Int? = null,
            actions: List<AiConversationAction> = emptyList(),
        ): AiConversationDetail =
            AiConversationDetail(
                id = id,
                workspaceId = workspaceId,
                boardId = boardId,
                title = "Conversation $id",
                createdAt = NOW,
                updatedAt = NOW,
                lastMessageAt = NOW,
                messages =
                    if (actions.isEmpty()) {
                        emptyList()
                    } else {
                        listOf(AiConversationMessage(2, id, "assistant", "response", NOW, actions = actions))
                    },
            )

        fun action(
            id: Long,
            status: String = "pending",
        ) = AiConversationAction(id, 2, "Apply", "Apply change", status = status, isAutoApplied = true, createdAt = NOW)

        fun quote(
            estimated: Int = 3,
            available: Int = 100,
            allowed: Boolean = true,
        ): Outcome<AiUsageQuote> =
            Outcome.Success(
                AiUsageQuote(
                    productCode = "kanban_tasker",
                    accountId = "account",
                    meterCode = "ai_chat_credits",
                    featureKey = "ai_assistant",
                    estimatedQuantity = estimated,
                    availableQuantity = available,
                    allowed = allowed,
                    insufficientQuantity = (estimated - available).coerceAtLeast(0),
                ),
            )

        fun successfulSend(
            conversationId: Long,
            detail: AiConversationDetail = conversation(conversationId, 1),
        ): Outcome<SendAiMessageResult> =
            Outcome.Success(
                SendAiMessageResult(
                    conversation = detail,
                    userMessage = AiConversationMessage(1, conversationId, "user", "request", NOW),
                    assistantMessage = AiConversationMessage(2, conversationId, "assistant", "response", NOW),
                ),
            )
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class KoraMutationRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeAiRepository
    private lateinit var contexts: FakeAiWorkspaceContextRepository
    private lateinit var viewModel: KoraConversationViewModel

    @Before fun prepare() {
        Dispatchers.setMain(dispatcher)
        repository = FakeAiRepository()
        contexts = FakeAiWorkspaceContextRepository()
        viewModel =
            KoraConversationViewModel(
                repository,
                FakeBillingRepository(),
                FakeWorkspaceRepository(1),
                contexts,
                SavedStateHandle(),
                FakeKoraTaskRepository(),
            )
    }

    @After fun finish() {
        Dispatchers.resetMain()
    }

    @Test
    fun `late retry failure cannot replace new conversation state`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            contexts.refreshHandler = { Outcome.Failure(AppError.Network("Refresh unavailable")) }
            repository.sendResults.add(
                KoraViewModelTest.successfulSend(
                    10,
                    KoraViewModelTest.conversation(10, 1, boardId = 5, actions = listOf(KoraViewModelTest.action(101))),
                ),
            )
            repository.loadResults.add(Outcome.Success(KoraViewModelTest.conversation(10, 1, boardId = 5)))
            viewModel.selectBoard(5)
            viewModel.updateDraft("Apply change")
            viewModel.send()
            advanceUntilIdle()
            val held = CompletableDeferred<Outcome<Unit>>()
            contexts.refreshHandler = { withContext(NonCancellable) { held.await() } }
            viewModel.retry()
            runCurrent()
            viewModel.newConversation()
            viewModel.updateDraft("Keep the new draft")
            held.complete(Outcome.Failure(AppError.Network("Old retry failed")))
            advanceUntilIdle()
            assertNull(viewModel.state.value.error)
            assertFalse(viewModel.state.value.retryAvailable)
            assertEquals("Keep the new draft", viewModel.state.value.draft)
            assertEquals(listOf(101L), repository.executedActionIds)
        }

    @Test
    fun `acknowledged actions retry only the context read and preserve the next draft`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val pending = KoraViewModelTest.conversation(10, 1, boardId = 5, actions = listOf(KoraViewModelTest.action(101)))
            repository.sendResults.add(KoraViewModelTest.successfulSend(10, pending))
            repository.loadResults.add(Outcome.Success(KoraViewModelTest.conversation(10, 1, boardId = 5)))
            contexts.refreshHandler = { Outcome.Failure(AppError.Network("Refresh unavailable")) }
            viewModel.selectBoard(5)
            viewModel.updateDraft("Apply the safe change")
            viewModel.send()
            advanceUntilIdle()
            assertEquals(listOf(101L), repository.executedActionIds)
            assertTrue(viewModel.state.value.retryAvailable)

            viewModel.updateDraft("Keep this next draft")
            contexts.refreshHandler = { Outcome.Success(Unit) }
            viewModel.retry()
            advanceUntilIdle()

            assertEquals(listOf(101L), repository.executedActionIds)
            assertEquals(1, repository.sendCalls.size)
            assertEquals(listOf(1 to 5, 1 to 5), contexts.refreshCalls)
            assertEquals("Keep this next draft", viewModel.state.value.draft)
            assertEquals(5, viewModel.state.value.selectedBoardId)
            assertNull(viewModel.state.value.error)
        }

    @Test
    fun `old post mutation refresh cannot publish into a new conversation`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val held = CompletableDeferred<Outcome<Unit>>()
            contexts.refreshHandler = { withContext(NonCancellable) { held.await() } }
            repository.sendResults.add(
                KoraViewModelTest.successfulSend(
                    10,
                    KoraViewModelTest.conversation(10, 1, boardId = 5, actions = listOf(KoraViewModelTest.action(101))),
                ),
            )
            repository.loadResults.add(Outcome.Success(KoraViewModelTest.conversation(10, 1, boardId = 5)))
            viewModel.selectBoard(5)
            viewModel.updateDraft("Apply change")
            viewModel.send()
            runCurrent()
            assertEquals(listOf(1 to 5), contexts.refreshCalls)

            viewModel.newConversation()
            viewModel.updateDraft("New conversation draft")
            held.complete(Outcome.Failure(AppError.Network("Old refresh failed")))
            advanceUntilIdle()

            assertNull(viewModel.state.value.current)
            assertNull(viewModel.state.value.error)
            assertFalse(viewModel.state.value.retryAvailable)
            assertEquals("New conversation draft", viewModel.state.value.draft)
            assertEquals(listOf(101L), repository.executedActionIds)
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class KoraBoardPagingTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeAiRepository
    private lateinit var catalog: BoardCatalogRepository
    private lateinit var viewModel: KoraConversationViewModel

    @Before fun prepare() {
        Dispatchers.setMain(dispatcher)
        repository = FakeAiRepository()
        catalog = mockk()
        every { catalog.collectionOwner } returns repository.collectionOwner
        coEvery { catalog.page(any(), any(), any(), any(), any(), any()) } returns page(120)
        coEvery { catalog.metadata(any(), any(), expectedOwner = any()) } coAnswers {
            Outcome.Success(Board(secondArg(), workspaceId = firstArg(), name = "Exact board ${secondArg<Int>()}"))
        }
        val contexts = FakeAiWorkspaceContextRepository().apply { boardOptionsError = AppError.Access("Whole catalog must not be read") }
        viewModel =
            KoraConversationViewModel(
                repository,
                FakeBillingRepository(),
                FakeWorkspaceRepository(1),
                contexts,
                SavedStateHandle(),
                FakeKoraTaskRepository(),
                boardCatalog = catalog,
            )
    }

    @After fun finish() = Dispatchers.resetMain()

    @Test
    fun `opening saved board context from All boards loads only exact metadata`() =
        runTest(dispatcher) {
            runCurrent()
            viewModel.updateDraft("Retain saved draft")
            repository.loadResults.add(Outcome.Success(KoraViewModelTest.conversation(5, 1, 120)))
            viewModel.open(5)
            runCurrent()
            assertEquals(120, viewModel.state.value.selectedBoardId)
            assertEquals(
                "Exact board 120",
                viewModel.state.value.boards
                    .single()
                    .name,
            )
            assertTrue(viewModel.state.value.boardContextLocked)
            assertTrue(viewModel.state.value.contextAvailable)
            assertFalse(viewModel.state.value.loading)
            assertEquals("Retain saved draft", viewModel.state.value.draft)
            coVerify(exactly = 1) { catalog.metadata(1, 120, expectedOwner = any()) }
            coVerify(exactly = 0) { catalog.page(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `new conversation metadata settles loading while older context response remains pending`() =
        runTest(dispatcher) {
            runCurrent()
            val pending = CompletableDeferred<Outcome<Board>>()
            coEvery { catalog.metadata(1, 120, expectedOwner = any()) } coAnswers { withContext(NonCancellable) { pending.await() } }
            repository.loadResults.add(Outcome.Success(KoraViewModelTest.conversation(5, 1, 120)))
            viewModel.open(5)
            runCurrent()
            assertTrue(viewModel.state.value.loading)
            assertFalse(viewModel.state.value.contextAvailable)
            viewModel.updateDraft("Keep newer draft")
            repository.loadResults.add(Outcome.Success(KoraViewModelTest.conversation(6, 1, 800)))
            viewModel.open(6)
            runCurrent()
            assertEquals(800, viewModel.state.value.selectedBoardId)
            assertEquals(
                "Exact board 800",
                viewModel.state.value.boards
                    .single()
                    .name,
            )
            assertFalse(viewModel.state.value.loading)
            assertTrue(viewModel.state.value.contextAvailable)
            pending.complete(Outcome.Success(Board(120, 1, name = "Late previous context")))
            runCurrent()
            assertEquals(800, viewModel.state.value.selectedBoardId)
            assertEquals(
                "Exact board 800",
                viewModel.state.value.boards
                    .single()
                    .name,
            )
            assertEquals("Keep newer draft", viewModel.state.value.draft)
            assertFalse(viewModel.state.value.loading)
        }

    @Test
    fun `unavailable saved context retains locked identity and draft with terminal loading`() =
        runTest(dispatcher) {
            runCurrent()
            viewModel.updateDraft("Do not discard")
            listOf(AppError.NotFound("Gone"), AppError.Access("Denied")).forEachIndexed { index, error ->
                val boardId = 120 + index
                coEvery { catalog.metadata(1, boardId, expectedOwner = any()) } returns Outcome.Failure(error)
                repository.loadResults.add(Outcome.Success(KoraViewModelTest.conversation(5L + index, 1, boardId)))
                viewModel.open(5L + index)
                runCurrent()
                assertEquals(boardId, viewModel.state.value.selectedBoardId)
                assertTrue(viewModel.state.value.boardContextLocked)
                assertFalse(viewModel.state.value.contextAvailable)
                assertFalse(viewModel.state.value.loading)
                assertEquals("Do not discard", viewModel.state.value.draft)
                assertEquals(error, viewModel.state.value.error)
            }
        }

    @Test
    fun `on demand context reauthorizes off page board and All boards preserves draft`() =
        runTest(dispatcher) {
            runCurrent()
            coEvery { catalog.page(1, "", null, false, null, expectedOwner = any()) } returns
                Outcome.Success(
                    BoardCatalogPage(CollectionPage(listOf(BoardCatalogItem(5, 1, "First board", "")), "next", "v1", 2)),
                )
            coEvery { catalog.page(1, "", "next", false, null, expectedOwner = any()) } returns page(120, totalCount = 2)
            assertTrue(viewModel.state.value.contextAvailable)
            assertFalse(
                viewModel.state.value.boardChoices!!
                    .visible,
            )
            coVerify(exactly = 0) { catalog.page(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { catalog.metadata(any(), any(), expectedOwner = any()) }
            viewModel.updateDraft("Keep this draft")
            viewModel.openBoardChoices()
            runCurrent()
            assertEquals(
                listOf(5),
                viewModel.state.value.boardChoices!!
                    .page.items
                    .map { it.id },
            )
            viewModel.loadMoreBoardChoices()
            runCurrent()
            assertEquals(
                listOf(5, 120),
                viewModel.state.value.boardChoices!!
                    .page.items
                    .map { it.id },
            )
            viewModel.selectBoard(120)
            assertTrue(viewModel.state.value.busy)
            runCurrent()
            assertEquals(120, viewModel.state.value.selectedBoardId)
            assertEquals(
                "Exact board 120",
                viewModel.state.value.boards
                    .single()
                    .name,
            )
            assertEquals("Keep this draft", viewModel.state.value.draft)
            assertFalse(
                viewModel.state.value.boardChoices!!
                    .visible,
            )
            coVerify(exactly = 1) { catalog.metadata(1, 120, expectedOwner = any()) }
            viewModel.openBoardChoices()
            runCurrent()
            viewModel.selectBoard(null)
            runCurrent()
            assertNull(viewModel.state.value.selectedBoardId)
            assertEquals("Keep this draft", viewModel.state.value.draft)
        }

    @Test
    fun `searched board context uses server discovery without replacing selected draft`() =
        runTest(dispatcher) {
            runCurrent()
            coEvery { catalog.page(1, "needle", null, false, null, expectedOwner = any()) } returns page(800)
            viewModel.updateDraft("Search preserves this")
            viewModel.openBoardChoices()
            runCurrent()
            viewModel.searchBoardChoices("needle")
            runCurrent()
            assertEquals(
                listOf(800),
                viewModel.state.value.boardChoices!!
                    .page.items
                    .map { it.id },
            )
            viewModel.selectBoard(800)
            runCurrent()
            assertEquals(800, viewModel.state.value.selectedBoardId)
            assertEquals("Search preserves this", viewModel.state.value.draft)
        }

    @Test
    fun `denied and mismatched choice preserve exact prior context and draft`() =
        runTest(dispatcher) {
            runCurrent()
            viewModel.updateDraft("Preserve me")
            viewModel.openBoardChoices()
            runCurrent()
            viewModel.selectBoard(120)
            runCurrent()
            coEvery { catalog.metadata(1, 120, expectedOwner = any()) } returns Outcome.Failure(AppError.Access("Removed"))
            viewModel.openBoardChoices()
            runCurrent()
            viewModel.selectBoard(120)
            runCurrent()
            assertEquals(120, viewModel.state.value.selectedBoardId)
            assertEquals("Preserve me", viewModel.state.value.draft)
            assertTrue(
                viewModel.state.value.boardChoices!!
                    .error is AppError.Access,
            )
            coEvery { catalog.metadata(1, 120, expectedOwner = any()) } returns Outcome.Success(Board(120, 99, name = "Wrong workspace"))
            viewModel.retryBoardChoices()
            runCurrent()
            viewModel.selectBoard(120)
            runCurrent()
            assertEquals(
                "Exact board 120",
                viewModel.state.value.boards
                    .single()
                    .name,
            )
            assertTrue(
                viewModel.state.value.boardChoices!!
                    .error is AppError.Conflict,
            )
        }

    @Test
    fun `same account generation replacement rejects a late selected board`() =
        runTest(dispatcher) {
            runCurrent()
            val pending = CompletableDeferred<Outcome<Board>>()
            coEvery { catalog.metadata(1, 120, expectedOwner = any()) } coAnswers { withContext(NonCancellable) { pending.await() } }
            viewModel.openBoardChoices()
            runCurrent()
            viewModel.selectBoard(120)
            runCurrent()
            assertTrue(viewModel.state.value.busy)
            repository.collectionOwner.value = CollectionOwner("test", 1, 2, 2)
            runCurrent()
            pending.complete(Outcome.Success(Board(120, 1, name = "Old owner")))
            runCurrent()
            assertNull(viewModel.state.value.selectedBoardId)
            assertTrue(
                viewModel.state.value.boards
                    .isEmpty(),
            )
            assertFalse(
                viewModel.state.value.boardChoices!!
                    .visible,
            )
        }

    @Test
    fun `closing selector cancels a late selection and locked chat cannot change context`() =
        runTest(dispatcher) {
            runCurrent()
            val pending = CompletableDeferred<Outcome<Board>>()
            coEvery { catalog.metadata(1, 120, expectedOwner = any()) } coAnswers { withContext(NonCancellable) { pending.await() } }
            viewModel.updateDraft("Unsent")
            viewModel.openBoardChoices()
            runCurrent()
            viewModel.selectBoard(120)
            runCurrent()
            viewModel.closeBoardChoices()
            pending.complete(Outcome.Success(Board(120, 1, name = "Late")))
            runCurrent()
            assertNull(viewModel.state.value.selectedBoardId)
            assertEquals("Unsent", viewModel.state.value.draft)
            repository.loadResults.add(Outcome.Success(KoraViewModelTest.conversation(5, 1, 120)))
            viewModel.open(5)
            runCurrent()
            viewModel.openBoardChoices()
            viewModel.selectBoard(null)
            runCurrent()
            assertTrue(viewModel.state.value.boardContextLocked)
            assertEquals(120, viewModel.state.value.selectedBoardId)
            assertFalse(
                viewModel.state.value.boardChoices!!
                    .visible,
            )
        }

    private fun page(
        id: Int,
        totalCount: Int = 1,
    ) = Outcome.Success(
        BoardCatalogPage(CollectionPage(listOf(BoardCatalogItem(id, 1, "Board $id", "")), null, "v1", totalCount)),
    )
}

@OptIn(ExperimentalCoroutinesApi::class)
class KoraWorkspacePagingTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeAiRepository
    private lateinit var contexts: FakeAiWorkspaceContextRepository
    private lateinit var workspaces: FakeWorkspaceRepository
    private lateinit var savedState: SavedStateHandle
    private lateinit var tasks: FakeKoraTaskRepository
    private lateinit var viewModel: KoraConversationViewModel

    @Before fun prepare() {
        Dispatchers.setMain(dispatcher)
        repository = FakeAiRepository()
        contexts = FakeAiWorkspaceContextRepository()
        workspaces = FakeWorkspaceRepository(1)
        savedState = SavedStateHandle()
        tasks = FakeKoraTaskRepository()
    }

    @After fun finish() = Dispatchers.resetMain()

    @Test
    fun `paged workspace choice discovers an uncached destination and preserves draft`() =
        runTest(dispatcher) {
            val catalog = mockk<WorkspaceCatalogRepository>()
            every { catalog.collectionOwner } returns repository.collectionOwner
            coEvery { catalog.page(any(), expectedOwner = any()) } returns
                Outcome.Success(
                    WorkspaceCatalogPage(CollectionPage(listOf(Workspace(800, "Remote choice")), null, "v1", 1), 1, 0),
                )
            viewModel = KoraConversationViewModel(repository, FakeBillingRepository(), workspaces, contexts, savedState, tasks, catalog)
            runCurrent()
            viewModel.configureWorkspaceSelection(true)
            viewModel.updateDraft("Keep this draft")
            coVerify(exactly = 0) { catalog.page(any(), expectedOwner = any()) }
            viewModel.openWorkspaceSelector()
            runCurrent()
            assertEquals(
                listOf(800),
                viewModel.state.value.workspaceChoices
                    ?.items
                    ?.map { it.id },
            )
            viewModel.selectWorkspace(800)
            runCurrent()
            assertEquals(800, viewModel.state.value.workspaceId)
            assertEquals("Keep this draft", viewModel.state.value.draft)
            assertFalse(viewModel.state.value.workspaceSelectorVisible)
            assertTrue(
                viewModel.state.value.workspaceChoices
                    ?.items
                    ?.isEmpty() == true,
            )
        }

    @Test
    fun `closed Kora workspace picker cancels pending catalog and preserves current context`() =
        runTest(dispatcher) {
            val catalog = mockk<WorkspaceCatalogRepository>()
            val pending = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            every { catalog.collectionOwner } returns repository.collectionOwner
            coEvery { catalog.page(any(), expectedOwner = any()) } coAnswers { pending.await() }
            viewModel = KoraConversationViewModel(repository, FakeBillingRepository(), workspaces, contexts, savedState, tasks, catalog)
            runCurrent()
            viewModel.configureWorkspaceSelection(true)
            viewModel.openWorkspaceSelector()
            runCurrent()
            viewModel.dismissWorkspaceSelector()
            pending.complete(Outcome.Success(WorkspaceCatalogPage(CollectionPage(listOf(Workspace(800, "Late")), null, "v1", 1), 1, 0)))
            runCurrent()
            assertEquals(1, viewModel.state.value.workspaceId)
            assertFalse(viewModel.state.value.workspaceSelectorVisible)
            assertTrue(
                viewModel.state.value.workspaceChoices
                    ?.items
                    ?.isEmpty() == true,
            )
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class KoraTaskLinkRecoveryTest {
    private val dispatcher = StandardTestDispatcher()
    private lateinit var repository: FakeAiRepository
    private lateinit var tasks: FakeKoraTaskRepository
    private lateinit var viewModel: KoraConversationViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        repository = FakeAiRepository()
        tasks = FakeKoraTaskRepository()
        viewModel =
            KoraConversationViewModel(
                repository,
                FakeBillingRepository(),
                FakeWorkspaceRepository(1),
                FakeAiWorkspaceContextRepository(),
                SavedStateHandle(),
                tasks,
            )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `missing task survives chat reload and a later valid lookup clears failure without sending AI`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            tasks.lookup = { _, _ -> Outcome.Failure(AppError.NotFound()) }
            repeat(2) {
                repository.loadResults.add(Outcome.Success(KoraViewModelTest.taskConversation()))
                viewModel.open(10)
                advanceUntilIdle()
                viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5", 2)
                advanceUntilIdle()
                assertTrue(viewModel.state.value.error is AppError.NotFound)
                assertFalse(viewModel.state.value.openingTask)
            }
            val opened = async { viewModel.effects.first() }
            runCurrent()
            tasks.lookup = { workspace, task ->
                Outcome.Success(KanbanTask(id = task, boardId = 8, title = "Restored", category = "Open", workspaceId = workspace))
            }
            viewModel.retry()
            runCurrent()

            assertEquals(KoraUiEffect.OpenTask(1, 61, 8), opened.await())
            assertNull(viewModel.state.value.error)
            assertFalse(viewModel.state.value.openingTask)
            assertEquals(listOf(1 to 61, 1 to 61, 1 to 61), tasks.requests)
            assertTrue(repository.sendCalls.isEmpty())
            assertTrue(repository.quoteCalls.isEmpty())
        }

    @Test
    fun `task link authentication access and network failures retain their actual categories`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.loadResults.add(Outcome.Success(KoraViewModelTest.taskConversation()))
            viewModel.open(10)
            advanceUntilIdle()
            val opened = async { viewModel.effects.first() }
            runCurrent()
            listOf(
                AppError.Authentication("Sign in again.", terminal = true),
                AppError.Access("Workspace access changed."),
                AppError.FeatureDenied("Access verification unavailable.", billingState = "unavailable"),
                AppError.Network("Cloud temporarily unavailable."),
            ).forEach { error ->
                tasks.lookup = { _, _ -> Outcome.Failure(error) }
                viewModel.openLink("/boards?workspaceId=1&taskId=61&boardId=5", 2)
                advanceUntilIdle()
                assertEquals(error, viewModel.state.value.error)
                assertFalse(viewModel.state.value.openingTask)
            }
            assertFalse(opened.isCompleted)
            opened.cancel()
            assertTrue(repository.sendCalls.isEmpty())
            assertTrue(repository.quoteCalls.isEmpty())
        }
}

@OptIn(ExperimentalCoroutinesApi::class)
class KoraLibraryViewModelTest {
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
    fun `old dialog target cannot confirm or dismiss newer target in same window`() =
        runTest(dispatcher) {
            val repository =
                FakeAiRepository().apply {
                    refreshResult = Outcome.Success(listOf(KoraViewModelTest.summary(2), KoraViewModelTest.summary(1)))
                }
            val viewModel = KoraLibraryViewModel(repository, FakeWorkspaceRepository(1))
            advanceUntilIdle()
            viewModel.requestDelete(
                viewModel.state.value.conversations
                    .first(),
            )
            val oldDialog = viewModel.state.value
            viewModel.requestDelete(
                viewModel.state.value.conversations
                    .last(),
            )
            assertTrue(viewModel.canUseWindow(oldDialog))
            assertFalse(viewModel.canUseDelete(oldDialog))
            if (viewModel.canUseDelete(oldDialog)) viewModel.confirmDelete()
            if (viewModel.canUseDelete(oldDialog)) viewModel.dismissDelete()
            advanceUntilIdle()
            assertEquals(KoraLibraryDeleteTarget.Conversation(1, "Conversation 1"), viewModel.state.value.pendingDelete)
            assertTrue(repository.deletedConversations.isEmpty())
            assertTrue(viewModel.canUseDelete(viewModel.state.value))
        }

    @Test
    fun `queued delete and navigation reject passive account replacement before collector`() =
        runTest(dispatcher) {
            val repository = FakeAiRepository().apply { refreshResult = Outcome.Success(listOf(KoraViewModelTest.summary(1))) }
            val viewModel = KoraLibraryViewModel(repository, FakeWorkspaceRepository(1))
            advanceUntilIdle()
            val rendered = viewModel.state.value
            val opened = mutableListOf<Long>()
            viewModel.openOwned(rendered, 1, opened::add)
            viewModel.requestDelete(rendered.conversations.single())
            viewModel.confirmDelete()
            repository.collectionOwner.value = CollectionOwner("test", 2, 2, 2)
            advanceUntilIdle()
            assertTrue(opened.isEmpty())
            assertTrue(repository.deletedConversations.isEmpty())
            assertFalse(viewModel.canUseRow(rendered, 1))
            assertFalse(viewModel.state.value.deleting)
        }

    @Test
    fun `delete all belongs to the library and remains available without AI entitlement`() =
        runTest(dispatcher) {
            val repository = FakeAiRepository().apply { refreshResult = Outcome.Success(listOf(KoraViewModelTest.summary(11))) }
            val viewModel = KoraLibraryViewModel(repository, FakeWorkspaceRepository(1))
            advanceUntilIdle()

            viewModel.requestDeleteAll()
            assertEquals(KoraLibraryDeleteTarget.All, viewModel.state.value.pendingDelete)
            assertEquals(0, repository.deleteAllCalls)

            viewModel.confirmDelete()
            advanceUntilIdle()

            assertEquals(1, repository.deleteAllCalls)
            assertTrue(
                viewModel.state.value.conversations
                    .isEmpty(),
            )
            assertNull(viewModel.state.value.pendingDelete)
        }

    @Test
    fun `old workspace refresh cannot publish into a new library workspace`() =
        runTest(dispatcher) {
            val repository = FakeAiRepository()
            val workspaces = FakeWorkspaceRepository(1)
            val viewModel = KoraLibraryViewModel(repository, workspaces)
            advanceUntilIdle()

            workspaces.selected.value = 2
            advanceUntilIdle()

            assertEquals(2, viewModel.state.value.workspaceId)
        }

    @Test
    fun `pages load on explicit request and deduplicate identities`() =
        runTest(dispatcher) {
            val repository =
                FakeAiRepository().apply {
                    windowBlock = { _, query ->
                        val ids = if (query.anchorConversationId == null) listOf(3L, 2L) else listOf(2L, 1L)
                        Outcome.Success(
                            CollectionPage(
                                ids.map(KoraViewModelTest::summary),
                                if (query.anchorConversationId ==
                                    null
                                ) {
                                    "next"
                                } else {
                                    null
                                },
                                "v1",
                                3,
                            ),
                        )
                    }
                }
            val viewModel = KoraLibraryViewModel(repository, FakeWorkspaceRepository(1))
            advanceUntilIdle()
            assertEquals(1, repository.pageCalls.size)
            assertEquals(2, viewModel.state.value.conversations.size)
            viewModel.loadMore()
            viewModel.loadMore()
            advanceUntilIdle()
            assertEquals(
                listOf(3L, 2L, 1L),
                viewModel.state.value.conversations
                    .map { it.id },
            )
            assertEquals(2, repository.pageCalls.size)
            assertEquals(3, viewModel.state.value.totalCount)
            viewModel.loadMore()
            advanceUntilIdle()
            assertEquals(2, repository.pageCalls.size)
        }

    @Test
    fun `changed collection automatically refreshes once then requires explicit action`() =
        runTest(dispatcher) {
            val repository =
                FakeAiRepository().apply {
                    windowBlock = { _, _ ->
                        if (pageCalls.size == 1) {
                            Outcome.Success(CollectionPage(listOf(KoraViewModelTest.summary(1)), "next", "v1", 2))
                        } else {
                            Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed"))
                        }
                    }
                }
            val viewModel = KoraLibraryViewModel(repository, FakeWorkspaceRepository(1))
            advanceUntilIdle()
            viewModel.loadMore()
            advanceUntilIdle()
            assertEquals(3, repository.pageCalls.size)
            assertTrue(viewModel.state.value.refreshRequired)
            assertEquals(
                listOf(1L),
                viewModel.state.value.conversations
                    .map { it.id },
            )
            viewModel.loadMore()
            advanceUntilIdle()
            assertEquals(3, repository.pageCalls.size)
        }

    @Test
    fun `account authority change clears old rows and reloads even in same workspace`() =
        runTest(dispatcher) {
            val repository =
                FakeAiRepository().apply {
                    refreshResult = Outcome.Success(listOf(KoraViewModelTest.summary(1)))
                }
            val viewModel = KoraLibraryViewModel(repository, FakeWorkspaceRepository(1))
            advanceUntilIdle()
            repository.collectionOwner.value = null
            advanceUntilIdle()
            assertTrue(
                viewModel.state.value.conversations
                    .isEmpty(),
            )
            assertNull(viewModel.state.value.nextCursor)
            repository.refreshResult = Outcome.Success(listOf(KoraViewModelTest.summary(2)))
            repository.collectionOwner.value = CollectionOwner("test", 2, 2, 2)
            advanceUntilIdle()
            assertEquals(
                listOf(2L),
                viewModel.state.value.conversations
                    .map { it.id },
            )
        }

    @Test
    fun `repeated cursor is rejected and revoked access removes loaded rows`() =
        runTest(dispatcher) {
            val repository =
                FakeAiRepository().apply {
                    windowBlock = { _, _ -> Outcome.Success(CollectionPage(listOf(KoraViewModelTest.summary(1)), "same", "v1", 2)) }
                }
            val viewModel = KoraLibraryViewModel(repository, FakeWorkspaceRepository(1))
            advanceUntilIdle()
            viewModel.loadMore()
            advanceUntilIdle()
            assertTrue(viewModel.state.value.refreshRequired)
            repository.windowBlock = { _, _ -> Outcome.Failure(AppError.Access("Permission removed")) }
            viewModel.refresh()
            advanceUntilIdle()
            assertTrue(
                viewModel.state.value.conversations
                    .isEmpty(),
            )
            assertNull(viewModel.state.value.nextCursor)
        }
}

internal data class SendCall(
    val content: String,
    val boardId: Int?,
    val clientMessageId: String,
    val contextMessages: List<AiChatContextMessage>,
)

internal class FakeAiRepository : AiRepository {
    var region =
        AiAvailability(true, null, "test")

    var availabilityBlock: (suspend () -> AiAvailability)? = null

    override suspend fun availability() = availabilityBlock?.invoke() ?: region

    var recovery: Outcome<AiExchangeRecovery?> = Outcome.Success(null)
    val recoveryCalls = mutableListOf<String>()

    override suspend fun recoverExchange(
        workspaceId: Int,
        conversationId: Long,
        clientMessageId: String,
    ): Outcome<AiExchangeRecovery?> {
        recoveryCalls += clientMessageId
        return recovery
    }

    private var latestLoaded: AiConversationDetail? = null
    private val storedConversations = mutableMapOf<Long, AiConversationDetail>()
    private val storedActions = mutableMapOf<Long, AiConversationAction>()

    fun updateStoredAction(action: AiConversationAction) {
        storedActions[action.id] = action
    }

    val messageWindowCalls = mutableListOf<AiMessagePageQuery>()
    val pendingPageCalls = mutableListOf<Pair<Long, String?>>()
    val fullLoadCalls = mutableListOf<Long>()
    var windowBlock: (suspend (Int, AiConversationPageQuery) -> Outcome<CollectionPage<AiConversationSummary>>)? = null
    var pendingPageBlock: (suspend (Int, Long, CollectionOwner?, String?) -> Outcome<CollectionPage<AiConversationAction>>)? = null

    override suspend fun messageWindow(
        workspaceId: Int,
        conversationId: Long,
        query: AiMessagePageQuery,
        owner: CollectionOwner?,
    ): Outcome<AiHistoryPage> {
        messageWindowCalls += query
        if (owner != null && collectionOwner.value != owner) return Outcome.Failure(AppError.Authentication("Changed owner"))
        val response =
            loadResults.removeFirstOrNull()
                ?: Outcome.Success(storedConversations[conversationId] ?: KoraViewModelTest.conversation(conversationId, workspaceId))
        return when (response) {
            is Outcome.Failure -> response
            is Outcome.Success -> {
                val detail =
                    response.value.copy(
                        messages =
                            response.value.messages.map { message ->
                                message.copy(actions = message.actions.map { storedActions[it.id] ?: it })
                            },
                    )
                rememberConversation(detail)
                messagePage(detail, query)
            }
        }
    }

    private fun messagePage(
        detail: AiConversationDetail,
        query: AiMessagePageQuery,
    ): Outcome<AiHistoryPage> {
        val rows =
            detail.messages.sortedWith(
                compareByDescending<AiConversationMessage> { it.createdAt }.thenByDescending { it.id },
            )
        val anchor = query.anchorMessageId
        val before = query.beforeMessageId
        val eligible =
            rows
                .filter { anchor == null || it.id <= anchor }
                .filter { before == null || it.id > before }
        val page = if (query.beforeMessageId == null) eligible.take(query.pageSize) else eligible.takeLast(query.pageSize)
        return Outcome.Success(
            AiHistoryPage(
                detail.copy(messages = page.asReversed()),
                CollectionPage(
                    page,
                    if (eligible.size >
                        page.size
                    ) {
                        "messages-next"
                    } else {
                        null
                    },
                    "canonical",
                    rows.size,
                ),
            ),
        )
    }

    override suspend fun conversationWindow(
        workspaceId: Int,
        query: AiConversationPageQuery,
        owner: CollectionOwner?,
    ): Outcome<CollectionPage<AiConversationSummary>> {
        pageCalls += workspaceId to query.cursor
        if (owner != null && collectionOwner.value != owner) return Outcome.Failure(AppError.Authentication("Changed owner"))
        windowBlock?.let { return it(workspaceId, query) }
        return when (val response = refreshResult) {
            is Outcome.Failure -> response
            is Outcome.Success ->
                Outcome.Success(
                    CollectionPage(
                        response.value
                            .sortedByDescending {
                                it.id
                            }.take(query.pageSize),
                        null,
                        "canonical",
                        response.value.size,
                    ),
                )
        }
    }

    override suspend fun pendingActionsPage(
        workspaceId: Int,
        conversationId: Long,
        owner: CollectionOwner?,
        cursor: String?,
    ): Outcome<CollectionPage<AiConversationAction>> {
        pendingPageCalls += conversationId to cursor
        if (owner != null && collectionOwner.value != owner) return Outcome.Failure(AppError.Authentication("Changed owner"))
        pendingPageBlock?.let { return it(workspaceId, conversationId, owner, cursor) }
        val ids =
            storedConversations[conversationId]
                ?.messages
                .orEmpty()
                .flatMap { it.actions }
                .map { it.id }
                .toSet()
        val all =
            storedActions.values
                .filter {
                    it.id in ids &&
                        it.isAutoApplied &&
                        it.status in setOf("pending", "executing", "execution_unknown")
                }.sortedBy { it.id }
        val after = cursor?.removePrefix("actions-after-")?.toLongOrNull()
        val remaining = all.filter { after == null || it.id > after }
        val rows = remaining.take(50)
        return Outcome.Success(
            CollectionPage(
                rows,
                if (remaining.size >
                    rows.size
                ) {
                    "actions-after-${rows.last().id}"
                } else {
                    null
                },
                "actions-canonical",
                if (cursor == null) all.size else null,
            ),
        )
    }

    private fun rememberConversation(detail: AiConversationDetail) {
        latestLoaded = detail
        storedConversations[detail.id] = detail
        detail.messages.flatMap { it.actions }.forEach { storedActions.putIfAbsent(it.id, it) }
    }

    override suspend fun historyPage(
        workspaceId: Int,
        conversationId: Long,
        cursor: String?,
    ): Outcome<AiHistoryPage> =
        when (val result = load(workspaceId, conversationId)) {
            is Outcome.Failure -> result
            is Outcome.Success -> {
                latestLoaded = result.value
                Outcome.Success(
                    AiHistoryPage(
                        result.value,
                        CollectionPage(result.value.messages, null, "legacy"),
                    ),
                )
            }
        }

    override suspend fun quoteHistory(
        workspaceId: Int,
        conversationId: Long,
    ): Outcome<List<AiChatContextMessage>> =
        Outcome.Success(latestLoaded?.messages.orEmpty().map { AiChatContextMessage(it.role, it.content) })

    override val collectionOwner =
        MutableStateFlow<CollectionOwner?>(
            CollectionOwner("test", 1, 1, 1),
        )
    var pageBlock: (suspend (Int, String?) -> Outcome<CollectionPage<AiConversationSummary>>)? = null
    val pageCalls = mutableListOf<Pair<Int, String?>>()

    override suspend fun page(
        workspaceId: Int,
        cursor: String?,
    ): Outcome<CollectionPage<AiConversationSummary>> {
        pageCalls += workspaceId to cursor
        pageBlock?.let { return it(workspaceId, cursor) }
        return when (val result = refresh(workspaceId)) {
            is Outcome.Success -> Outcome.Success(CollectionPage(result.value, null, "legacy"))
            is Outcome.Failure -> result
        }
    }

    private val conversationFlows = mutableMapOf<Int, MutableStateFlow<List<AiConversationSummary>>>()
    val quoteCalls = mutableListOf<AiUsageQuoteRequest>()
    val sendCalls = mutableListOf<SendCall>()
    val createBoardIds = mutableListOf<Int?>()
    val executedActionIds = mutableListOf<Long>()
    val quoteResults = ArrayDeque<Outcome<AiUsageQuote>>()
    val sendResults = ArrayDeque<Outcome<SendAiMessageResult>>()
    val loadResults = ArrayDeque<Outcome<AiConversationDetail>>()
    val actionResults = ArrayDeque<Outcome<AiConversationAction>>()
    var quoteBlock: (suspend (AiUsageQuoteRequest) -> Outcome<AiUsageQuote>)? = null
    var sendBlock: (suspend (AiMessageSendRequest) -> Outcome<SendAiMessageResult>)? = null
    var actionBlock: (suspend (Long) -> Outcome<AiConversationAction>)? = null
    var refreshResult: Outcome<List<AiConversationSummary>> = Outcome.Success(emptyList())
    var createCalls = 0
    var deleteAllCalls = 0
    val deletedConversations = mutableListOf<Pair<Int, Long>>()

    override fun conversations(workspaceId: Int): Flow<List<AiConversationSummary>> =
        conversationFlows.getOrPut(workspaceId) { MutableStateFlow(emptyList()) }

    override suspend fun refresh(workspaceId: Int): Outcome<List<AiConversationSummary>> = refreshResult

    override suspend fun create(
        workspaceId: Int,
        boardId: Int?,
        title: String?,
    ): Outcome<AiConversationDetail> {
        createCalls += 1
        createBoardIds += boardId
        return Outcome.Success(KoraViewModelTest.conversation(10, workspaceId, boardId))
    }

    override suspend fun load(
        workspaceId: Int,
        conversationId: Long,
    ): Outcome<AiConversationDetail> {
        fullLoadCalls += conversationId
        return loadResults.removeFirstOrNull() ?: Outcome.Success(KoraViewModelTest.conversation(conversationId, workspaceId))
    }

    override suspend fun quote(request: AiUsageQuoteRequest): Outcome<AiUsageQuote> {
        quoteCalls += request
        return quoteBlock?.invoke(request) ?: quoteResults.removeFirstOrNull() ?: KoraViewModelTest.quote()
    }

    override suspend fun send(request: AiMessageSendRequest): Outcome<SendAiMessageResult> {
        sendCalls += SendCall(request.content, request.boardId, request.clientMessageId, request.contextMessages)
        val result =
            sendBlock?.invoke(request)
                ?: sendResults.removeFirstOrNull()
                ?: KoraViewModelTest.successfulSend(
                    request.conversationId,
                    KoraViewModelTest.conversation(request.conversationId, request.workspaceId, request.boardId),
                )
        if (result is Outcome.Success) rememberConversation(result.value.conversation)
        return result
    }

    override suspend fun executeAction(
        workspaceId: Int,
        conversationId: Long,
        actionId: Long,
    ): Outcome<AiConversationAction> {
        executedActionIds += actionId
        val result =
            actionBlock?.invoke(actionId) ?: actionResults.removeFirstOrNull()
                ?: Outcome.Success(KoraViewModelTest.action(actionId, status = "applied"))
        if (result is Outcome.Success) storedActions[actionId] = result.value
        return result
    }

    override suspend fun delete(
        workspaceId: Int,
        conversationId: Long,
    ): Outcome<Unit> {
        deletedConversations += workspaceId to conversationId
        return Outcome.Success(Unit)
    }

    override suspend fun deleteAll(): Outcome<Unit> {
        deleteAllCalls += 1
        return Outcome.Success(Unit)
    }
}

internal class FakeAiWorkspaceContextRepository : AiWorkspaceContextRepository {
    val refreshCalls = mutableListOf<Pair<Int, Int?>>()
    var refreshHandler: suspend () -> Outcome<Unit> = { Outcome.Success(Unit) }
    var boardOptionsError: AppError? = null
    private val boards = listOf(Board(5, workspaceId = 1, name = "Roadmap"), Board(6, workspaceId = 1, name = "Launch"))

    override suspend fun boardOptions(workspaceId: Int): Outcome<List<Board>> =
        boardOptionsError?.let { Outcome.Failure(it) } ?: Outcome.Success(boards)

    override suspend fun load(
        workspaceId: Int,
        boardId: Int?,
    ): Outcome<AiWorkspaceContext> = Outcome.Success(AiWorkspaceContext(workspaceId, "Workspace $workspaceId", emptyList()))

    override suspend fun refreshAfterMutation(
        workspaceId: Int,
        boardId: Int?,
    ): Outcome<Unit> {
        refreshCalls += workspaceId to boardId
        return refreshHandler()
    }
}

internal class FakeBillingRepository(
    aiEnabled: Boolean = true,
    initial: BillingOverview = BillingOverview(aiCredits = BillingAiCredits(aiEnabled = aiEnabled, totalRemaining = 100)),
) : BillingRepository {
    private val mutableOverview = MutableStateFlow(initial)
    override val overview: StateFlow<BillingOverview?> = mutableOverview

    override suspend fun refresh(): Outcome<BillingOverview> = Outcome.Success(mutableOverview.value)

    override suspend fun playCatalog(): Outcome<GooglePlayCatalog> = error("Not used")

    override suspend fun purchaseContext(): Outcome<GooglePlayPurchaseContext> = error("Not used")

    override suspend fun verifyPurchase(
        token: String,
        productId: String,
        type: PlayProductType,
    ): Outcome<GooglePlayPurchaseResult> = error("Not used")

    override suspend fun managementUrl(returnUrl: String): Outcome<String?> = error("Not used")
}

internal class FakeWorkspaceRepository(
    initialWorkspaceId: Int,
) : WorkspaceRepository {
    val selected = MutableStateFlow<Int?>(initialWorkspaceId)
    override val selectedWorkspaceId: StateFlow<Int?> = selected
    val items =
        MutableStateFlow(
            listOf(
                Workspace(1, "Workspace 1", boardCount = 2, listCount = 1),
                Workspace(2, "Workspace 2", boardCount = 1, listCount = 3),
            ),
        )
    override val workspaces: Flow<List<Workspace>> = items

    override suspend fun refresh(): Outcome<List<Workspace>> = Outcome.Success(emptyList())

    override suspend fun select(workspaceId: Int): Outcome<Unit> {
        selected.value = workspaceId
        return Outcome.Success(Unit)
    }

    override suspend fun create(draft: WorkspaceDraft): Outcome<Workspace> = error("Not used")

    override suspend fun update(
        workspaceId: Int,
        draft: WorkspaceDraft,
    ): Outcome<Workspace> = error("Not used")

    override suspend fun archive(workspaceId: Int): Outcome<Unit> = error("Not used")

    override suspend fun restore(workspaceId: Int): Outcome<Workspace> = error("Not used")

    override suspend fun deletionImpact(workspaceId: Int): Outcome<WorkspaceDeletionImpact> = error("Not used")

    override suspend fun deletePermanently(
        workspaceId: Int,
        confirmation: String,
    ): Outcome<Unit> = error("Not used")

    override suspend fun startExport(workspaceId: Int): Outcome<WorkspaceExportJob> = error("Not used")

    override suspend fun exportJob(exportId: String): Outcome<WorkspaceExportJob> = error("Not used")

    override suspend fun exportDownloadLink(exportId: String): Outcome<WorkspaceExportDownloadLink> = error("Not used")

    override suspend fun cancelExport(exportId: String): Outcome<Unit> = error("Not used")
}
