package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.MoveTaskRequest
import com.johnsontech.kanbantasker.core.model.MoveTaskResult
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class BoardTaskDataSourceTest {
    @Test
    fun `validated copy receipt survives owner replacement during actual response without catalog reads`() =
        runTest {
            val fixture = Fixture()
            val started = CompletableDeferred<Unit>()
            val response = CompletableDeferred<Unit>()
            val receipt = TaskListItem(71, 12, "Copied", workspaceId = 9)
            coEvery { fixture.api.copyTaskToList(9, 12, any()) } coAnswers {
                started.complete(Unit)
                response.await()
                receipt
            }
            val result = async { fixture.repository.copyTaskToList(9, 12, 42) }
            started.await()
            fixture.replaceAccount()
            response.complete(Unit)
            assertEquals(Outcome.Success(receipt), result.await())
            io.mockk.coVerify(exactly = 1) { fixture.api.copyTaskToList(9, 12, any()) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `copy rejects malformed and foreign successful receipts instead of retaining acknowledgement`() =
        runTest {
            val fixture = Fixture()
            for (receipt in listOf(
                TaskListItem(0, 12, "Bad"),
                TaskListItem(71, 13, "Bad"),
                TaskListItem(71, 12, "Bad", workspaceId = 10),
            )) {
                coEvery { fixture.api.copyTaskToList(9, 12, any()) } returns receipt
                org.junit.Assert.assertTrue(fixture.repository.copyTaskToList(9, 12, 42) is Outcome.Failure)
            }
            io.mockk.coVerify(exactly = 3) { fixture.api.copyTaskToList(9, 12, any()) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `copy without acknowledged response preserves transport uncertainty`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.copyTaskToList(9, 12, any()) } throws HttpException(Response.error<Unit>(503, "{}".toResponseBody()))
            org.junit.Assert.assertTrue((fixture.repository.copyTaskToList(9, 12, 42) as Outcome.Failure).error is AppError.Network)
            io.mockk.coVerify(exactly = 1) { fixture.api.copyTaskToList(9, 12, any()) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `acknowledged move returns its receipt without a duplicate board refresh`() =
        runTest {
            val fixture = Fixture()
            val request = MoveTaskRequest(category = "Review", clientMoveId = "move-42")
            val receipt =
                MoveTaskResult(
                    task = KanbanTask(id = 42, boardId = 7, title = "Moved", category = "Review", workspaceId = 9),
                    affectedTasks = emptyList(),
                    clientMoveId = request.clientMoveId,
                )
            coEvery { fixture.api.moveTask(9, 42, request) } returns receipt

            assertEquals(Outcome.Success(receipt), fixture.repository.moveTask(9, 42, request))

            io.mockk.coVerify(exactly = 1) { fixture.api.moveTask(9, 42, request) }
            io.mockk.coVerify(exactly = 0) { fixture.api.boardCatalogPage(any(), any(), any(), any(), any(), any(), true) }
            io.mockk.coVerify(exactly = 0) { fixture.api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `deleted task returns typed unavailable result from real HTTP mapper without cached fallback`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.task(9, 42) } throws
                HttpException(
                    Response.error<Unit>(
                        404,
                        """{"title":"Not Found","status":404}""".toResponseBody("application/problem+json".toMediaType()),
                    ),
                )

            assertEquals(Outcome.Failure(AppError.NotFound()), fixture.repository.task(9, 42))
            io.mockk.coVerify(exactly = 1) { fixture.api.task(9, 42) }
            io.mockk.coVerify(exactly = 0) { fixture.api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `task reads exact server record without loading all tasks or using cache`() =
        runTest {
            val fixture = Fixture()
            val task = KanbanTask(id = 42, boardId = 7, title = "Current board", category = "Open", workspaceId = 9)
            coEvery { fixture.api.task(9, 42) } returns task
            assertEquals(Outcome.Success(task), fixture.repository.task(9, 42))
            io.mockk.coVerify(exactly = 1) { fixture.api.task(9, 42) }
            io.mockk.coVerify(exactly = 0) { fixture.api.taskCatalogPage(any(), any(), any(), any(), any(), any()) }
        }

    @Test
    fun `create returns the server id without task catalogs or cache hydration`() =
        runTest {
            val fixture = Fixture()
            val created = KanbanTask(id = 42, boardId = 3, title = "Created", category = "To Do")
            coEvery { fixture.api.createTask(9, draft()) } returns created
            assertEquals(Outcome.Success(created), fixture.repository.saveTask(9, draft()))
            io.mockk.coVerify(exactly = 1) { fixture.api.createTask(9, draft()) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `update changing boards uses the acknowledged record without reading either board`() =
        runTest {
            val fixture = Fixture()
            val requested = draft().copy(id = 42, boardId = 4)
            val saved = KanbanTask(id = 42, boardId = 4, title = "Created", category = "To Do")
            coEvery { fixture.api.updateTask(9, 42, requested) } returns saved
            assertEquals(Outcome.Success(saved), fixture.repository.saveTask(9, requested))
            io.mockk.coVerify(exactly = 1) { fixture.api.updateTask(9, 42, requested) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `unit mutations do not locate tasks or enumerate board data`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.archiveTask(9, 42) } returns Response.success(Unit)
            coEvery { fixture.api.deleteTask(9, 42) } returns Response.success(Unit)
            coEvery { fixture.api.deleteStep(9, 42, 5) } returns Response.success(Unit)
            coEvery { fixture.api.deleteTaskActivity(9, 42, 6) } returns Response.success(Unit)
            assertEquals(Outcome.Success(Unit), fixture.repository.archiveTask(9, 42))
            assertEquals(Outcome.Success(Unit), fixture.repository.deleteTask(9, 42))
            assertEquals(Outcome.Success(Unit), fixture.repository.deleteStep(9, 42, 5))
            assertEquals(Outcome.Success(Unit), fixture.repository.deleteActivity(9, 42, 6))
            io.mockk.coVerify(exactly = 1) { fixture.api.archiveTask(9, 42) }
            io.mockk.coVerify(exactly = 1) { fixture.api.deleteTask(9, 42) }
            io.mockk.coVerify(exactly = 1) { fixture.api.deleteStep(9, 42, 5) }
            io.mockk.coVerify(exactly = 1) { fixture.api.deleteTaskActivity(9, 42, 6) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `unsuccessful unit mutation responses are not mistaken for confirmed writes`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.archiveTask(9, 42) } returns Response.error(429, "{}".toResponseBody())
            coEvery { fixture.api.deleteTask(9, 42) } returns Response.error(403, "{}".toResponseBody())
            coEvery { fixture.api.deleteStep(9, 42, 5) } returns Response.error(404, "{}".toResponseBody())
            coEvery { fixture.api.deleteTaskActivity(9, 42, 6) } returns Response.error(500, "{}".toResponseBody())
            org.junit.Assert.assertTrue((fixture.repository.archiveTask(9, 42) as Outcome.Failure).error is AppError.RateLimited)
            org.junit.Assert.assertTrue(fixture.repository.deleteTask(9, 42) is Outcome.Failure)
            org.junit.Assert.assertTrue((fixture.repository.deleteStep(9, 42, 5) as Outcome.Failure).error is AppError.NotFound)
            org.junit.Assert.assertTrue(fixture.repository.deleteActivity(9, 42, 6) is Outcome.Failure)
            io.mockk.coVerify(exactly = 1) { fixture.api.archiveTask(9, 42) }
            io.mockk.coVerify(exactly = 1) { fixture.api.deleteTask(9, 42) }
            io.mockk.coVerify(exactly = 1) { fixture.api.deleteStep(9, 42, 5) }
            io.mockk.coVerify(exactly = 1) { fixture.api.deleteTaskActivity(9, 42, 6) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `checklist mutations return their exact receipts without a subsequent board read`() =
        runTest {
            val fixture = Fixture()
            val draftStep = TaskStep(0, 42, "Step", false, 0)
            val created = draftStep.copy(id = 5)
            val updated = created.copy(isComplete = true)
            coEvery { fixture.api.createStep(9, 42, any()) } returns created
            coEvery { fixture.api.updateStep(9, 42, any()) } returns updated
            assertEquals(Outcome.Success(created), fixture.repository.saveStep(9, 42, draftStep))
            assertEquals(Outcome.Success(updated), fixture.repository.saveStep(9, 42, updated))
            io.mockk.coVerify(exactly = 1) { fixture.api.createStep(9, 42, any()) }
            io.mockk.coVerify(exactly = 1) { fixture.api.updateStep(9, 42, any()) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `comment create and update do not turn a confirmed write into a read failure`() =
        runTest {
            val fixture = Fixture()
            val created =
                com.johnsontech.kanbantasker.core.model.TaskActivityEntry(
                    6,
                    42,
                    7,
                    "Tester",
                    "Comment",
                    com.johnsontech.kanbantasker.core.model
                        .InstantValue(java.time.Instant.parse("2026-10-01T00:00:00Z")),
                )
            val updated = created.copy(body = "Updated")
            coEvery { fixture.api.addTaskActivity(9, 42, any()) } returns created
            coEvery { fixture.api.updateTaskActivity(9, 42, 6, any()) } returns updated
            assertEquals(Outcome.Success(created), fixture.repository.addActivity(9, 42, "Comment"))
            assertEquals(Outcome.Success(updated), fixture.repository.updateActivity(9, 42, 6, "Updated"))
            io.mockk.coVerify(exactly = 1) { fixture.api.addTaskActivity(9, 42, any()) }
            io.mockk.coVerify(exactly = 1) { fixture.api.updateTaskActivity(9, 42, 6, any()) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `owned save admission refusal prevents transport dispatch`() =
        runTest {
            val fixture = Fixture()
            val owner =
                com.johnsontech.kanbantasker.core.model
                    .CollectionOwner("development", 7, 1, 1)
            org.junit.Assert.assertTrue(fixture.repository.saveOwnedTask(9, draft(), owner) { false } is Outcome.Failure)
            io.mockk.coVerify(exactly = 0) { fixture.api.createTask(any(), any()) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `owned save acknowledged identity survives original account retirement without reload`() =
        runTest {
            val fixture = Fixture()
            val owner =
                com.johnsontech.kanbantasker.core.model
                    .CollectionOwner("development", 7, 1, 1)
            val receipt = KanbanTask(42, 3, "Created", category = "To Do", workspaceId = 9)
            coEvery { fixture.api.createTask(9, any()) } answers {
                fixture.replaceAccount()
                receipt
            }
            assertEquals(Outcome.Success(receipt), fixture.repository.saveOwnedTask(9, draft(), owner) { true })
            io.mockk.coVerify(exactly = 1) { fixture.api.createTask(9, any()) }
            fixture.verifyNoOtherRequests()
        }

    @Test
    fun `owned save missing acknowledgement is typed uncertain and never automatically repeated`() =
        runTest {
            val fixture = Fixture()
            val owner =
                com.johnsontech.kanbantasker.core.model
                    .CollectionOwner("development", 7, 1, 1)
            coEvery { fixture.api.createTask(9, any()) } throws java.io.IOException("Connection lost")
            val result = fixture.repository.saveOwnedTask(9, draft(), owner) { true }
            assertEquals("task_save_uncertain", ((result as Outcome.Failure).error as AppError.Conflict).code)
            io.mockk.coVerify(exactly = 1) { fixture.api.createTask(9, any()) }
            fixture.verifyNoOtherRequests()
        }

    private class Fixture {
        private val sessionState = MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(7, "Tester", "tester@example.com")))
        private val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
        private val session =
            mockk<SessionRepository> {
                every { state } returns sessionState
                every { generation } returns 1L
            }
        private val access =
            mockk<AccessRepository> {
                every { state } returns accessState
                every { generation } returns 1L
            }
        val api = mockk<KanbanApiService>()
        private val cache = mockk<DocumentCache>()
        private val support =
            RepositorySupport(
                sessionRepository = session,
                accessRepository = access,
                environment =
                    EnvironmentConfig(
                        name = "development",
                        apiBaseUrl = "http://10.0.2.2:5002/",
                        webBaseUrl = "http://10.0.2.2:5173/",
                        applicationId = "test",
                        versionName = "test",
                        playBillingEnabled = false,
                    ),
                errorMapper = NetworkErrorMapper(),
            )
        private val context = BoardDataContext(access, session, cache, api, support)
        val repository = DefaultBoardRepository(context)

        fun replaceAccount() {
            sessionState.value = SessionState.Authenticated(AuthUser(8, "Replacement", "replacement@example.com"))
        }

        fun verifyNoOtherRequests() {
            io.mockk.confirmVerified(api)
            io.mockk.verify { cache wasNot Called }
        }
    }

    private companion object {
        fun draft() = TaskDraft(boardId = 3, title = "Created", category = "To Do")
    }
}
