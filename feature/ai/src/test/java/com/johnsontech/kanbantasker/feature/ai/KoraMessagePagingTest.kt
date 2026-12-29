package com.johnsontech.kanbantasker.feature.ai

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AiRepository
import com.johnsontech.kanbantasker.core.model.AiConversationDetail
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiExchangeRecovery
import com.johnsontech.kanbantasker.core.model.AiHistoryPage
import com.johnsontech.kanbantasker.core.model.AiMessagePageQuery
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SendAiMessageResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class KoraMessagePagingTest {
    private val repository = mockk<AiRepository>()
    private var state = KoraUiState(draft = "Unsaved draft")
    private val paging = KoraMessagePaging(repository, { state }, { state = it }) { _, _ -> }

    @Test
    fun `older pages merge chronologically and retain unsaved draft`() =
        runTest {
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } returns Outcome.Success(page(listOf(3, 2), "older"))
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(anchorMessageId = 2), null) } returns
                Outcome.Success(page(listOf(2, 1), null))
            load(null)
            assertEquals(listOf(2L, 3L), state.current?.messages?.map { it.id })
            load("older")
            assertEquals(listOf(1L, 2L, 3L), state.current?.messages?.map { it.id })
            assertEquals("Unsaved draft", state.draft)
            assertNull(state.messageCursor)
            coVerify(exactly = 0) { repository.load(any(), any()) }
        }

    @Test
    fun `revision conflict refreshes current real identity once then requires explicit recovery`() =
        runTest {
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } returns Outcome.Success(page(listOf(3), "older"))
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(anchorMessageId = 3), null) } returns
                Outcome.Failure(AppError.Conflict("Changed", "paging_collection_changed"))
            load(null)
            paging.observe(KoraHistoryViewport(3, 0))
            load("older")
            assertTrue(state.messageRefreshRequired)
            assertFalse(state.messageLoading)
            coVerify(exactly = 1) { repository.messageWindow(1, 10, AiMessagePageQuery(), null) }
            coVerify(exactly = 2) { repository.messageWindow(1, 10, AiMessagePageQuery(anchorMessageId = 3), null) }
        }

    @Test
    fun `late result cannot publish after ownership changes`() =
        runTest {
            var owns = true
            val response = CompletableDeferred<Outcome<AiHistoryPage>>()
            val entered = CompletableDeferred<Unit>()
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } coAnswers {
                entered.complete(Unit)
                response.await()
            }
            val request = async { paging.load(1, 10, null, { owns }) { state = state.copy(current = it) } }
            runCurrent()
            assertTrue(entered.isCompleted)
            owns = false
            response.complete(Outcome.Success(page(listOf(3), null)))
            request.await()
            assertNull(state.current)
        }

    @Test
    fun `access removal clears messages and expired cursor requires refresh`() =
        runTest {
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } returns Outcome.Success(page(listOf(3), "older"))
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(anchorMessageId = 3), null) } returns
                Outcome.Failure(AppError.Validation("Expired", code = "paging_cursor_invalid"))
            load(null)
            load("older")
            assertTrue(state.messageRefreshRequired)
            state = state.copy(contextAvailable = true, pendingActionCursor = "protected-action-cursor", pendingActionCount = 50)
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(anchorMessageId = 3), null) } returns
                Outcome.Failure(AppError.Access("Removed"))
            load("older")
            assertNull(state.current)
            assertNull(state.messageCursor)
            assertFalse(state.contextAvailable)
            assertNull(state.pendingActionCursor)
            assertNull(state.pendingActionCount)
        }

    @Test
    fun `pending outgoing uses exact completion beyond recent page without full history`() =
        runTest {
            state = state.copy(pendingOutgoing = KoraOutgoingMessage("request-id", "Original", 10, false))
            val accepted = page(listOf(1, 2), null).conversation
            val result = SendAiMessageResult(accepted, accepted.messages[0], accepted.messages[1], incremental = true)
            coEvery { repository.recoverExchange(1, 10, "request-id") } returns
                Outcome.Success(AiExchangeRecovery("completed", null, result))
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } returns Outcome.Success(page(listOf(3), "older"))
            load(null)
            assertEquals(listOf(3L), state.current?.messages?.map { it.id })
            assertEquals(listOf(1L, 2L), state.acknowledgedMessages.map { it.id })
            coVerify(exactly = 0) { repository.load(any(), any()) }
            coVerify(exactly = 0) { repository.send(any()) }
        }

    @Test
    fun `represented acknowledged pair is deduplicated by accepted canonical identities`() =
        runTest {
            state = state.copy(acknowledgedMessages = page(listOf(1, 2), null).conversation.messages)
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } returns Outcome.Success(page(listOf(3, 2, 1), null))
            load(null)
            assertEquals(listOf(1L, 2L, 3L), state.current?.messages?.map { it.id })
            assertTrue(state.acknowledgedMessages.isEmpty())
        }

    @Test
    fun `known completion survives failed bounded read without replay or changing new draft`() =
        runTest {
            val recoveryPaging =
                KoraMessagePaging(
                    repository,
                    { state },
                    { state = it },
                    recovered = { state = state.copy(pendingOutgoing = null) },
                ) { _, _ -> }
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } returns Outcome.Success(page(listOf(3), "older"))
            recoveryPaging.load(1, 10, null, { true }) { state = state.copy(current = it) }
            recoveryPaging.observe(KoraHistoryViewport(3, 7))
            assertEquals(3, state.messageTotalCount)
            assertTrue(state.messageCursor != null)
            state =
                state.copy(
                    pendingOutgoing = KoraOutgoingMessage("request-id", "Original", 10, false),
                    messageHasNewer = true,
                    draft = "New unsaved draft",
                )
            val accepted = page(listOf(1, 2), null).conversation
            val result = SendAiMessageResult(accepted, accepted.messages[0], accepted.messages[1], incremental = true)
            coEvery { repository.recoverExchange(1, 10, "request-id") } returns
                Outcome.Success(AiExchangeRecovery("completed", null, result))
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } returns Outcome.Failure(AppError.Network("Offline"))
            recoveryPaging.newest(1, 10, null, { true }) { state = state.copy(current = it) }
            assertEquals(listOf(3L), state.current?.messages?.map { it.id })
            assertEquals(listOf(1L, 2L), state.acknowledgedMessages.map { it.id })
            assertEquals("New unsaved draft", state.draft)
            assertTrue(state.messageRefreshRequired)
            assertNull(state.pendingOutgoing)
            assertNull(state.messageTotalCount)
            assertNull(state.messageCursor)
            assertFalse(state.messageHasNewer)
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(anchorMessageId = 3), null) } returns
                Outcome.Success(page(listOf(3, 2, 1), null))
            recoveryPaging.load(1, 10, null, { true }) { state = state.copy(current = it) }
            assertEquals(3, state.messageTotalCount)
            assertEquals(KoraHistoryViewport(3, 7), state.messageViewport)
            assertFalse(state.messageRefreshRequired)
            assertTrue(state.acknowledgedMessages.isEmpty())
            assertEquals("New unsaved draft", state.draft)
            coVerify(exactly = 1) { repository.recoverExchange(1, 10, "request-id") }
            coVerify(exactly = 0) { repository.load(any(), any()) }
            coVerify(exactly = 0) { repository.send(any()) }
        }

    @Test
    fun `queued reader loses ownership before dispatch and cannot publish`() =
        runTest {
            val response = CompletableDeferred<Outcome<AiHistoryPage>>()
            val entered = CompletableDeferred<Unit>()
            var ownsQueued = true
            coEvery { repository.messageWindow(1, 10, AiMessagePageQuery(), null) } coAnswers {
                entered.complete(Unit)
                response.await()
            }
            val first = async { load(null) }
            runCurrent()
            assertTrue(entered.isCompleted)
            val queued = async { paging.newest(1, 10, null, { ownsQueued }) { state = state.copy(current = it) } }
            runCurrent()
            ownsQueued = false
            response.complete(Outcome.Success(page(listOf(3), null)))
            first.await()
            queued.await()
            assertEquals(listOf(3L), state.current?.messages?.map { it.id })
            coVerify(exactly = 1) { repository.messageWindow(any(), any(), any(), any()) }
        }

    private suspend fun load(cursor: String?) = paging.load(1, 10, cursor, { true }) { state = state.copy(current = it) }

    private fun page(
        ids: List<Int>,
        cursor: String?,
    ): AiHistoryPage {
        val date = InstantValue(Instant.parse("2026-09-26T00:00:00Z"))
        val messages = ids.map { AiConversationMessage(it.toLong(), 10, "user", "Message $it", date) }
        val detail = AiConversationDetail(10, 1, null, "Fixture", date, date, date, messages)
        return AiHistoryPage(detail, CollectionPage(messages, cursor, "revision-1", 3))
    }
}
