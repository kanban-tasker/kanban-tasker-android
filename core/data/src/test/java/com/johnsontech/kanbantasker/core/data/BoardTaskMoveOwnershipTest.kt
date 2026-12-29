package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.BoardTaskMove
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskOrder
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class BoardTaskMoveOwnershipTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val intent = BoardTaskMove(2, 8, 4, "Review", "100", "move-8", beforeTaskId = 9)
    private val receipt =
        MoveTaskResult(KanbanTask(8, 2, "Task", category = "Review", positionKey = 50), listOf(TaskOrder(8, "Review", 50)), "move-8", "107")

    @Test fun `same account stale access owner cannot issue a guarded write`() =
        runTest {
            val fixture = Fixture()
            val result = fixture.repository.move(1, intent, owner.copy(accessGeneration = 2))
            assertTrue(result is Outcome.Failure && result.error is AppError.Authentication)
            coVerify(exactly = 0) { fixture.api.moveBoardTask(any(), any(), any()) }
        }

    @Test fun `held server receipt loses authority after same account revalidation`() =
        runTest {
            val fixture = Fixture()
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.api.moveBoardTask(1, 8, any()) } coAnswers {
                started.complete(Unit)
                release.await()
                receipt
            }
            val result = async { fixture.repository.move(1, intent, owner) }
            started.await()
            fixture.accessGeneration++
            release.complete(Unit)
            val outcome = result.await()
            assertTrue(outcome is Outcome.Failure && outcome.error is AppError.Access)
            coVerify(exactly = 1) { fixture.api.moveBoardTask(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.api.boardTaskSummaryPage(any(), any()) }
        }

    @Test fun `held server receipt never publishes into a replacement sign in generation`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.moveBoardTask(1, 8, any()) } answers {
                fixture.sessionGeneration++
                receipt
            }
            val result = fixture.repository.move(1, intent, owner)
            assertTrue(result is Outcome.Failure && result.error is AppError.Authentication)
            coVerify(exactly = 1) { fixture.api.moveBoardTask(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.api.moveTask(any(), any(), any()) }
        }

    private inner class Fixture {
        var sessionGeneration = 2L
        var accessGeneration = 3L
        val api = mockk<KanbanApiService>()
        private val session =
            mockk<SessionRepository> {
                every { state } returns
                    MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(7, "Fixture", "fixture@example.test")))
                every { generation } answers { sessionGeneration }
            }
        private val access =
            mockk<AccessRepository> {
                every { state } returns MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
                every { generation } answers { accessGeneration }
            }
        private val ownerSource =
            mockk<WorkspaceCatalogRepository> {
                every { collectionOwner } returns MutableStateFlow<CollectionOwner?>(owner)
            }
        private val support =
            RepositorySupport(
                session,
                access,
                EnvironmentConfig("development", "https://fixture.invalid/", "https://fixture.invalid/", "fixture", "test", false),
                NetworkErrorMapper(),
            )
        val repository = DefaultBoardTaskMoveRepository(ownerSource, api, support)
    }
}
