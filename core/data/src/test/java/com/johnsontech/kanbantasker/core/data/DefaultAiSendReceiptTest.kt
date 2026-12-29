package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AiAvailability
import com.johnsontech.kanbantasker.core.model.AiConversationMessage
import com.johnsontech.kanbantasker.core.model.AiConversationPageQuery
import com.johnsontech.kanbantasker.core.model.AiConversationSummary
import com.johnsontech.kanbantasker.core.model.AiMessageSendRequest
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AiExchangeResultWire
import com.johnsontech.kanbantasker.core.network.CollectionPageWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class DefaultAiSendReceiptTest {
    @Test
    fun `conversation seeks reject lost anchor witness and incorrect display ordering`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.pagingCapabilities() } returns
                PagingCapabilitiesWire(1, 50, 100, listOf("ai-conversations", "ai-conversation-anchors"))
            val rows = listOf(30L, 20L).map { receipt().conversation.copy(id = it) }
            var response = CollectionPageWire(rows, collectionVersion = "v1", totalCount = 3, isAnchoredWindow = true)
            coEvery { fixture.api.aiConversationsPage(1, null, 50, 30, null) } coAnswers { response }
            val query = AiConversationPageQuery(anchorConversationId = 30)
            assertTrue(fixture.repository.conversationWindow(1, query, null) is Outcome.Success)
            for (invalid in listOf(
                response.copy(isAnchoredWindow = false),
                response.copy(items = listOf(rows.last())),
                response.copy(items = rows + rows.first().copy(id = 40)),
                response.copy(totalCount = null),
            )) {
                response = invalid
                assertTrue(fixture.repository.conversationWindow(1, query, null) is Outcome.Failure)
            }
            fixture.verifyNoHistory()
        }

    @Test
    fun `validated original exchange survives account replacement at actual response`() =
        runTest {
            val fixture = Fixture()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.api.sendAiExchange(1, 10, any()) } coAnswers {
                started.complete(Unit)
                release.await()
                receipt()
            }
            val operation = async { fixture.repository.send(request()) }
            started.await()
            fixture.replaceAccount()
            release.complete(Unit)
            val outcome = operation.await() as Outcome.Success
            assertEquals(listOf(11L, 12L), listOf(outcome.value.userMessage.id, outcome.value.assistantMessage.id))
            coVerify(exactly = 1) { fixture.api.sendAiExchange(1, 10, any()) }
            fixture.verifyNoHistory()
        }

    @Test
    fun `queued capability completion after owner change performs no send`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.pagingCapabilities() } coAnswers {
                fixture.replaceAccount()
                capabilities()
            }
            assertTrue(fixture.repository.send(request()) is Outcome.Failure)
            coVerify(exactly = 0) { fixture.api.sendAiExchange(any(), any(), any()) }
            fixture.verifyNoHistory()
        }

    @Test
    fun `malformed scope identity and role receipts are not acknowledgements`() =
        runTest {
            val fixture = Fixture()
            val valid = receipt()
            val invalid =
                listOf(
                    valid.copy(conversation = valid.conversation.copy(workspaceId = 2)),
                    valid.copy(conversation = valid.conversation.copy(id = 20)),
                    valid.copy(userMessage = valid.userMessage.copy(id = 0)),
                    valid.copy(assistantMessage = valid.assistantMessage.copy(id = 11)),
                    valid.copy(userMessage = valid.userMessage.copy(conversationId = 20)),
                    valid.copy(userMessage = valid.userMessage.copy(clientMessageId = "different")),
                    valid.copy(assistantMessage = valid.assistantMessage.copy(role = "user")),
                )
            for (value in invalid) {
                coEvery { fixture.api.sendAiExchange(1, 10, any()) } returns value
                assertTrue(fixture.repository.send(request()) is Outcome.Failure)
            }
            coVerify(exactly = invalid.size) { fixture.api.sendAiExchange(1, 10, any()) }
            fixture.verifyNoHistory()
        }

    private class Fixture {
        private val sessionState =
            MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(7, "Fixture", "fixture@example.test")))
        private val session =
            mockk<SessionRepository> {
                every { state } returns sessionState
                every { generation } returns 1L
            }
        private val access =
            mockk<AccessRepository> {
                every { state } returns MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
                every { generation } returns 1L
            }
        val api = mockk<KanbanApiService>()
        private val cache = mockk<DocumentCache>()
        private val support =
            RepositorySupport(
                session,
                access,
                EnvironmentConfig("development", "http://localhost/", "http://localhost/", "test", "test", false),
                NetworkErrorMapper(),
            )
        val repository =
            DefaultAiRepository(
                access,
                session,
                api,
                cache,
                support,
                AiAvailabilityRepository {
                    AiAvailability(true, null, "test")
                },
            )

        init {
            coEvery { api.pagingCapabilities() } returns capabilities()
        }

        fun replaceAccount() {
            sessionState.value = SessionState.Authenticated(AuthUser(8, "New", "new@example.test"))
        }

        fun verifyNoHistory() {
            coVerify(exactly = 0) { api.aiConversation(any(), any()) }
            coVerify(exactly = 0) { api.aiMessagesPage(any(), any(), any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.sendAiMessage(any(), any(), any()) }
        }
    }

    private companion object {
        val NOW = InstantValue(Instant.parse("2026-10-04T12:00:00Z"))

        fun capabilities() = PagingCapabilitiesWire(1, 50, 100, listOf("ai-exchanges"))

        fun request() = AiMessageSendRequest(1, 10, "Original", null, "original-id", emptyList())

        fun receipt() =
            AiExchangeResultWire(
                AiConversationSummary(10, 1, null, "Conversation", NOW, NOW, NOW),
                AiConversationMessage(11, 10, "user", "Original", NOW, clientMessageId = "original-id"),
                AiConversationMessage(12, 10, "assistant", "Answer", NOW),
            )
    }
}
