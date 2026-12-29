package com.johnsontech.kanbantasker.feature.ai

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.model.AiConversationAction
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.action
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.conversation
import com.johnsontech.kanbantasker.feature.ai.KoraViewModelTest.Companion.successfulSend
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class KoraBoundedOwnershipTest {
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

    @Test
    fun `status refresh never executes a newly pending action`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val unresolved = action(101, status = "execution_unknown")
            repository.loadResults.add(Outcome.Success(conversation(11, 1, actions = listOf(unresolved))))
            viewModel.open(11)
            advanceUntilIdle()
            repository.updateStoredAction(unresolved.copy(status = "pending"))
            viewModel.updateDraft("Preserve this draft")
            viewModel.resumePendingActions()
            advanceUntilIdle()
            assertEquals(
                "pending",
                viewModel.state.value.pendingActions
                    .single()
                    .status,
            )
            assertTrue(repository.executedActionIds.isEmpty())
            assertEquals("Preserve this draft", viewModel.state.value.draft)
        }

    @Test
    fun `retry after a failed status refresh stays read only`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val unresolved = action(101, status = "execution_unknown")
            repository.loadResults.add(Outcome.Success(conversation(11, 1, actions = listOf(unresolved))))
            viewModel.open(11)
            advanceUntilIdle()
            repository.pendingPageBlock = { _, _, _, _ -> Outcome.Failure(AppError.Network("Status unavailable")) }
            viewModel.resumePendingActions()
            advanceUntilIdle()
            repository.pendingPageBlock = null
            repository.updateStoredAction(unresolved.copy(status = "pending"))
            viewModel.retry()
            advanceUntilIdle()
            assertTrue(repository.executedActionIds.isEmpty())
            assertEquals(
                "pending",
                viewModel.state.value.pendingActions
                    .single()
                    .status,
            )
        }

    @Test
    fun `review next action page never executes its pending actions`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val actions = (1L..51L).map { action(it, status = if (it == 51L) "pending" else "execution_unknown") }
            repository.loadResults.add(Outcome.Success(conversation(11, 1, actions = actions)))
            viewModel.open(11)
            advanceUntilIdle()
            viewModel.resumePendingActions()
            advanceUntilIdle()
            assertEquals(
                listOf(51L),
                viewModel.state.value.pendingActions
                    .map { it.id },
            )
            assertTrue(repository.executedActionIds.isEmpty())
        }

    @Test
    fun `pending status recovery reads one bounded batch and only explicit continuation reads next`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val actions = (1L..51L).map { action(it, status = "execution_unknown") }
            repository.loadResults.add(Outcome.Success(conversation(11, 1, actions = actions)))
            viewModel.open(11)
            advanceUntilIdle()
            assertEquals(50, viewModel.state.value.pendingActions.size)
            assertEquals(51, viewModel.state.value.pendingActionCount)
            assertEquals(1, repository.pendingPageCalls.size)
            assertTrue(repository.executedActionIds.isEmpty())
            assertTrue(repository.fullLoadCalls.isEmpty())
            viewModel.resumePendingActions()
            advanceUntilIdle()
            assertEquals(
                listOf(51L),
                viewModel.state.value.pendingActions
                    .map { it.id },
            )
            assertEquals(51, viewModel.state.value.pendingActionCount)
            assertEquals(2, repository.pendingPageCalls.size)
            assertTrue(repository.executedActionIds.isEmpty())
            assertNull(viewModel.state.value.pendingActionCursor)
        }

    @Test
    fun `held pending action response cannot dispatch after conversation replacement`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val entered = CompletableDeferred<Unit>()
            val response = CompletableDeferred<Outcome<CollectionPage<AiConversationAction>>>()
            repository.pendingPageBlock = { _, _, _, _ ->
                entered.complete(Unit)
                withContext(NonCancellable) { response.await() }
            }
            repository.loadResults.add(Outcome.Success(conversation(11, 1)))
            viewModel.open(11)
            runCurrent()
            assertTrue(entered.isCompleted)
            viewModel.newConversation()
            viewModel.updateDraft("New owner draft")
            response.complete(Outcome.Success(CollectionPage(listOf(action(101)), null, "actions-new", 1)))
            advanceUntilIdle()
            assertNull(viewModel.state.value.current)
            assertTrue(
                viewModel.state.value.pendingActions
                    .isEmpty(),
            )
            assertEquals("New owner draft", viewModel.state.value.draft)
            assertTrue(repository.executedActionIds.isEmpty())
            assertTrue(repository.sendCalls.isEmpty())
        }

    @Test
    fun `held manual action ACK survives failed bounded read without replay and preserves new draft`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val pending = listOf(action(101).copy(isAutoApplied = false), action(102).copy(isAutoApplied = false))
            repository.loadResults.add(Outcome.Success(conversation(11, 1, actions = pending)))
            viewModel.open(11)
            advanceUntilIdle()
            val entered = CompletableDeferred<Unit>()
            val response = CompletableDeferred<Outcome<AiConversationAction>>()
            repository.actionBlock = { _ ->
                entered.complete(Unit)
                response.await()
            }
            repository.loadResults.add(Outcome.Failure(AppError.Network("Read unavailable")))
            viewModel.executeAction(101)
            runCurrent()
            assertTrue(entered.isCompleted)
            viewModel.updateDraft("Keep newer draft")
            response.complete(Outcome.Success(pending.first().copy(status = "applied", success = true)))
            advanceUntilIdle()
            assertEquals(
                "applied",
                viewModel.state.value.current
                    ?.messages
                    ?.flatMap { it.actions }
                    ?.first { it.id == 101L }
                    ?.status,
            )
            assertTrue(viewModel.state.value.messageRefreshRequired)
            viewModel.executeAction(101)
            advanceUntilIdle()
            assertEquals(listOf(101L), repository.executedActionIds)
            assertEquals("Keep newer draft", viewModel.state.value.draft)
            assertTrue(repository.fullLoadCalls.isEmpty())
            repository.actionBlock = null
            viewModel.retry()
            advanceUntilIdle()
            assertFalse(viewModel.state.value.messageRefreshRequired)
            viewModel.executeAction(102)
            advanceUntilIdle()
            assertEquals(listOf(101L, 102L), repository.executedActionIds)
            assertEquals("Keep newer draft", viewModel.state.value.draft)
            assertTrue(repository.sendCalls.isEmpty())
        }

    @Test
    fun `held manual action ACK cannot publish into another account or replay`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val pending = action(101).copy(isAutoApplied = false)
            repository.loadResults.add(Outcome.Success(conversation(11, 1, actions = listOf(pending))))
            viewModel.open(11)
            advanceUntilIdle()
            val entered = CompletableDeferred<Unit>()
            val response = CompletableDeferred<Outcome<AiConversationAction>>()
            repository.actionBlock = { _ ->
                entered.complete(Unit)
                withContext(NonCancellable) { response.await() }
            }
            viewModel.executeAction(101)
            runCurrent()
            assertTrue(entered.isCompleted)
            repository.collectionOwner.value = CollectionOwner("test", 2, 2, 2)
            runCurrent()
            viewModel.updateDraft("New account draft")
            response.complete(Outcome.Success(pending.copy(status = "applied")))
            advanceUntilIdle()
            assertNull(viewModel.state.value.current)
            assertEquals("New account draft", viewModel.state.value.draft)
            assertEquals(listOf(101L), repository.executedActionIds)
            assertTrue(repository.sendCalls.isEmpty())
        }

    @Test
    fun `off window known pair allows next explicit send after accepted read`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            viewModel.updateDraft("First request")
            viewModel.send()
            advanceUntilIdle()
            assertEquals(2, viewModel.state.value.acknowledgedMessages.size)
            assertFalse(viewModel.state.value.messageRefreshRequired)
            viewModel.updateDraft("Next request")
            viewModel.send()
            advanceUntilIdle()
            assertEquals(2, repository.sendCalls.size)
            assertEquals("Next request", repository.sendCalls.last().content)
            assertEquals(2, viewModel.state.value.acknowledgedMessages.size)
            assertTrue(repository.fullLoadCalls.isEmpty())
        }

    @Test
    fun `known send retires original saved identity before passive replacement owner publication`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            repository.sendBlock = {
                repository.collectionOwner.value = CollectionOwner("test", 2, 2, 2)
                successfulSend(it.conversationId)
            }
            viewModel.updateDraft("Original request")
            viewModel.send()
            advanceUntilIdle()
            assertNull(savedState.get<String>("kora.outgoing.id"))
            assertNull(viewModel.state.value.current)
            viewModel.updateDraft("Replacement draft")
            assertEquals("Replacement draft", viewModel.state.value.draft)
            assertEquals(1, repository.sendCalls.size)
            assertTrue(
                viewModel.state.value.acknowledgedMessages
                    .isEmpty(),
            )
        }

    @Test
    fun `known send withdraws old count through failed read and explicit retry restores authoritative metadata`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val template = (successfulSend(11) as Outcome.Success).value.userMessage
            val old = conversation(11, 1).copy(messages = (101L..160L).map { template.copy(id = it) })
            repository.loadResults.add(Outcome.Success(old))
            viewModel.open(11)
            advanceUntilIdle()
            val retainedIds =
                viewModel.state.value.current
                    ?.messages
                    ?.map { it.id }
            assertEquals(60, viewModel.state.value.messageTotalCount)
            assertTrue(viewModel.state.value.messageCursor != null)
            repository.sendBlock = {
                viewModel.updateDraft("New draft after dispatch")
                successfulSend(it.conversationId)
            }
            repository.loadResults.add(Outcome.Failure(AppError.Network("Follow-up unavailable")))
            viewModel.updateDraft("Send once")
            viewModel.send()
            advanceUntilIdle()
            assertEquals(
                retainedIds,
                viewModel.state.value.current
                    ?.messages
                    ?.map { it.id },
            )
            assertEquals(
                listOf(1L, 2L),
                viewModel.state.value.acknowledgedMessages
                    .map { it.id },
            )
            assertNull(viewModel.state.value.messageTotalCount)
            assertNull(viewModel.state.value.messageCursor)
            assertFalse(viewModel.state.value.messageHasNewer)
            assertTrue(viewModel.state.value.messageRefreshRequired)
            assertNull(viewModel.state.value.pendingOutgoing)
            assertEquals("New draft after dispatch", viewModel.state.value.draft)
            viewModel.send()
            advanceUntilIdle()
            assertEquals(1, repository.sendCalls.size)
            repository.loadResults.add(Outcome.Success(old))
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(60, viewModel.state.value.messageTotalCount)
            assertTrue(viewModel.state.value.messageCursor != null)
            assertFalse(viewModel.state.value.messageRefreshRequired)
            assertEquals("New draft after dispatch", viewModel.state.value.draft)
            assertEquals(1, repository.sendCalls.size)
            assertTrue(repository.fullLoadCalls.isEmpty())
        }

    @Test
    fun `refresh unresolved action reads terminal result without repeating execution or losing draft`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val executing = action(101, status = "executing")
            repository.loadResults.add(Outcome.Success(conversation(11, 1, actions = listOf(executing))))
            viewModel.open(11)
            advanceUntilIdle()
            viewModel.updateDraft("Keep this newer draft")
            val visibleMessage = requireNotNull(viewModel.state.value.current).messages.first().id
            viewModel.observeMessageViewport(KoraHistoryViewport(visibleMessage, 0, viewModel.state.value.messageReaderGeneration))
            viewModel.resumePendingActions()
            advanceUntilIdle()
            assertTrue(repository.executedActionIds.isEmpty())
            assertEquals(
                "executing",
                viewModel.state.value.pendingActions
                    .single()
                    .status,
            )

            repository.updateStoredAction(executing.copy(status = "applied", success = true, resultContent = "Created once"))
            viewModel.resumePendingActions()
            advanceUntilIdle()
            assertEquals(
                "applied",
                viewModel.state.value.current
                    ?.messages
                    ?.single()
                    ?.actions
                    ?.single()
                    ?.status,
            )
            assertEquals(0, viewModel.state.value.pendingActionCount)
            assertNull(repository.messageWindowCalls.last().anchorMessageId)
            assertTrue(
                viewModel.state.value.pendingActions
                    .isEmpty(),
            )
            assertTrue(repository.executedActionIds.isEmpty())
            assertTrue(repository.sendCalls.isEmpty())
            assertEquals("Keep this newer draft", viewModel.state.value.draft)
            assertTrue(repository.fullLoadCalls.isEmpty())
        }

    @Test
    fun `status refresh preserves an older history window instead of jumping to newest`() =
        runTest(dispatcher) {
            advanceUntilIdle()
            val template = (successfulSend(11) as Outcome.Success).value.userMessage
            val unresolved = action(101, status = "execution_unknown")
            val detail =
                conversation(11, 1).copy(
                    messages = (1L..400L).map { template.copy(id = it, actions = if (it == 400L) listOf(unresolved) else emptyList()) },
                )
            repository.loadResults.add(Outcome.Success(detail))
            viewModel.open(11)
            advanceUntilIdle()
            repeat(7) {
                viewModel.loadOlderMessages()
                advanceUntilIdle()
            }
            assertTrue(viewModel.state.value.messageHasNewer)
            val visibleMessage = requireNotNull(viewModel.state.value.current).messages.first().id
            viewModel.observeMessageViewport(KoraHistoryViewport(visibleMessage, 0, viewModel.state.value.messageReaderGeneration))
            viewModel.updateDraft("Keep my historical draft")

            viewModel.resumePendingActions()
            advanceUntilIdle()

            assertEquals(visibleMessage, repository.messageWindowCalls.last().anchorMessageId)
            val refreshedIds = requireNotNull(viewModel.state.value.current).messages.map { it.id }
            assertTrue(visibleMessage in refreshedIds)
            assertFalse(400L in refreshedIds)
            assertTrue(viewModel.state.value.messageHasNewer)
            assertEquals("Keep my historical draft", viewModel.state.value.draft)
            assertTrue(repository.executedActionIds.isEmpty())
            assertTrue(repository.fullLoadCalls.isEmpty())
        }

    private fun createViewModel(billing: BillingRepository = FakeBillingRepository()): KoraConversationViewModel =
        KoraConversationViewModel(repository, billing, workspaces, contexts, savedState, tasks)
}
