package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskActivityCreateCommand
import com.johnsontech.kanbantasker.core.model.TaskActivityDeleteCommand
import com.johnsontech.kanbantasker.core.model.TaskActivityEntry
import com.johnsontech.kanbantasker.core.model.TaskStep
import com.johnsontech.kanbantasker.core.model.TaskStepCompletionCommand
import com.johnsontech.kanbantasker.core.model.TaskStepReadQuery
import com.johnsontech.kanbantasker.core.model.TaskStepTitleCommand
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.time.Instant

class TaskEditorChildMutationOwnershipTest {
    private val owner = CollectionOwner("development", 7, 2, 3)
    private val step = TaskStep(8, 41, "Current title", false, -42)
    private val edit = TaskStepTitleCommand(9, 41, 8, " Updated title ", "Current title")
    private val deletion = TaskStepReadQuery(9, 41, 8)

    @Test
    fun `stale access generation cannot dispatch editor child write`() =
        runTest {
            val fixture = Fixture()
            val result = fixture.checklist.rename(owner.copy(accessGeneration = 2), edit)
            assertTrue(result is Outcome.Failure && result.error is AppError.Authentication)
            coVerify(exactly = 0) { fixture.api.taskStep(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.api.renameTaskStep(any(), any(), any(), any()) }
        }

    @Test
    fun `completion preserves concurrent rename and position without point read`() =
        runTest {
            val fixture = Fixture()
            val renamed = step.copy(title = "Renamed elsewhere", position = 700)
            coEvery { fixture.api.setTaskStepCompletion(9, 41, 8, any()) } answers {
                renamed.copy(isComplete = arg<com.johnsontech.kanbantasker.core.network.TaskStepCompletionWire>(3).isComplete)
            }
            val result = fixture.checklist.setCompletion(owner, TaskStepCompletionCommand(9, 41, 8, true))
            assertEquals(Outcome.Success(renamed.copy(isComplete = true)), result)
            coVerify(exactly = 0) { fixture.api.taskStep(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.api.updateStep(any(), any(), any()) }
        }

    @Test
    fun `rename preserves concurrent completion and passes original title`() =
        runTest {
            val fixture = Fixture()
            val completed = step.copy(isComplete = true, position = 700)
            coEvery { fixture.api.renameTaskStep(9, 41, 8, any()) } answers {
                val request = arg<com.johnsontech.kanbantasker.core.network.TaskStepTitleWire>(3)
                assertEquals("Current title", request.expectedTitle)
                completed.copy(title = request.title)
            }
            val result = fixture.checklist.rename(owner, edit)
            assertEquals(Outcome.Success(completed.copy(title = "Updated title")), result)
            coVerify(exactly = 0) { fixture.api.taskStep(any(), any(), any()) }
            coVerify(exactly = 0) { fixture.api.updateStep(any(), any(), any()) }
        }

    @Test
    fun `acknowledged content write stays known after owner retirement`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.taskStep(9, 41, 8) } returns step
            coEvery { fixture.api.renameTaskStep(9, 41, 8, any()) } answers {
                fixture.sessionGeneration++
                step
            }
            val result = fixture.checklist.rename(owner, edit)
            assertTrue(result is Outcome.Success)
            assertEquals(step, (result as Outcome.Success).value)
            coVerify(exactly = 1) { fixture.api.renameTaskStep(any(), any(), any(), any()) }
        }

    @Test
    fun `acknowledged deletion is not a retryable stale owner failure`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.deleteStep(9, 41, 8) } answers {
                fixture.accessGeneration++
                Response.success(Unit)
            }
            assertTrue(fixture.checklist.delete(owner, deletion) is Outcome.Success)
            coVerify(exactly = 1) { fixture.api.deleteStep(any(), any(), any()) }
        }

    @Test
    fun `rejected deletion never becomes acknowledged success`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.deleteStep(9, 41, 8) } returns Response.error(403, "Denied".toResponseBody())
            assertTrue(fixture.checklist.delete(owner, deletion) is Outcome.Failure)
        }

    @Test
    fun `activity add keeps known receipt without full task refresh`() =
        runTest {
            val fixture = Fixture()
            val receipt = TaskActivityEntry(6, 41, authorDisplayName = "Fixture", body = "Comment", createdAt = InstantValue(Instant.EPOCH))
            coEvery { fixture.api.addTaskActivity(9, 41, any()) } answers {
                fixture.sessionGeneration++
                receipt
            }
            val result = fixture.activity.add(owner, TaskActivityCreateCommand(9, 41, " Comment "))
            assertTrue(result is Outcome.Success)
            assertEquals(receipt, (result as Outcome.Success).value)
            coVerify(exactly = 1) { fixture.api.addTaskActivity(9, 41, match { it.body == "Comment" }) }
            coVerify(exactly = 0) { fixture.api.task(any(), any()) }
        }

    @Test
    fun `activity deletion rejects stale owner before network`() =
        runTest {
            val fixture = Fixture()
            fixture.sessionGeneration++
            assertTrue(fixture.activity.delete(owner, TaskActivityDeleteCommand(9, 41, 6)) is Outcome.Failure)
            coVerify(exactly = 0) { fixture.api.deleteTaskActivity(any(), any(), any()) }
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
        private val support =
            RepositorySupport(
                session,
                access,
                EnvironmentConfig("development", "https://fixture.invalid/", "https://fixture.invalid/", "fixture", "test", false),
                NetworkErrorMapper(),
            )
        private val context = BoardDataContext(access, session, mockk(), api, support)
        val checklist = DefaultTaskChecklistRepository(context)
        val activity = DefaultTaskActivityRepository(context)
    }
}
