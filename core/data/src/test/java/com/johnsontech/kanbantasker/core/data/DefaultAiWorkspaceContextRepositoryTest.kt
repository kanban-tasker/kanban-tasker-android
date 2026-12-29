package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.AiWorkspaceContextWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultAiWorkspaceContextRepositoryTest {
    @Test fun `post mutation read preserves selected scope without catalog or editable snapshot drains`() =
        runTest {
            val fixture = Fixture()
            for (board in listOf(null, 5)) {
                coEvery { fixture.api.aiWorkspaceContext(1, board) } returns context()
                assertTrue(fixture.repository.refreshAfterMutation(1, board) is Outcome.Success)
                coVerify(exactly = 1) { fixture.api.aiWorkspaceContext(1, board) }
            }
            fixture.verifyNoDrain()
        }

    @Test fun `missing contract and network failure never fall back to full snapshots`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.aiWorkspaceContext(1, 5) } throws IOException("offline")
            assertTrue(fixture.repository.refreshAfterMutation(1, 5) is Outcome.Failure)
            coEvery { fixture.api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, emptyList())
            assertTrue(fixture.repository.refreshAfterMutation(1, 5) is Outcome.Failure)
            coVerify(exactly = 1) { fixture.api.aiWorkspaceContext(1, 5) }
            fixture.verifyNoDrain()
        }

    @Test fun `owner change during post mutation read rejects the old authority`() =
        runTest {
            val fixture = Fixture()
            val held = CompletableDeferred<AiWorkspaceContextWire>()
            coEvery { fixture.api.aiWorkspaceContext(1, 5) } coAnswers { held.await() }
            val result = async { fixture.repository.refreshAfterMutation(1, 5) }
            runCurrent()
            fixture.generation++
            fixture.sessionState.value = SessionState.Authenticated(AuthUser(2, "Other", "other@example.com"))
            held.complete(context())
            assertTrue((result.await() as Outcome.Failure).error is AppError.Authentication)
            fixture.verifyNoDrain()
        }

    private class Fixture {
        val sessionState = MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(1, "Tester", "tester@example.com")))
        var generation = 1L
        private val session =
            mockk<SessionRepository> {
                every { state } returns sessionState
                every { generation } answers { this@Fixture.generation }
            }
        private val access =
            mockk<AccessRepository> {
                every { state } returns MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
                every { generation } returns 1L
            }
        val api = mockk<KanbanApiService>()
        private val boards = mockk<BoardRepository>()
        private val environment = EnvironmentConfig("development", "http://10.0.2.2:5002/", "http://10.0.2.2:5173/", "test", "test", false)
        val repository =
            DefaultAiWorkspaceContextRepository(boards, api, RepositorySupport(session, access, environment, NetworkErrorMapper()))

        init {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("ai-workspace-context"))
        }

        fun verifyNoDrain() {
            coVerify(exactly = 0) { boards.refresh(any()) }
            coVerify(exactly = 0) { boards.refreshBoard(any(), any()) }
        }
    }

    private companion object {
        fun context() =
            AiWorkspaceContextWire(
                1,
                "Workspace",
                "android-v1",
                "revision",
                10_000,
                listOf(AiWorkspaceContextWire.ContextBoard(5, "Selected", emptyList())),
                listOf(AiWorkspaceContextWire.ContextTask(7, 5, "Task", "Open", "None", tags = "", activityEntries = emptyList())),
            )
    }
}
