package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.ListItemConversion
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskList
import com.johnsontech.kanbantasker.core.model.TaskListDraft
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.model.TaskListItemDraft
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.ToggleItemRequest
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class ListWriteOwnershipTest {
    private val current = CollectionOwner("development", 7, 2, 3)
    private val session = mockk<SessionRepository>()
    private val access = mockk<AccessRepository>()
    private val api = mockk<KanbanApiService>()
    private val environment = EnvironmentConfig("development", "http://localhost/", "http://localhost/", "test", "test", false)
    private val repository = DefaultListWriteRepository(api, RepositorySupport(session, access, environment, NetworkErrorMapper()))
    private val draft = TaskListDraft(name = "List")
    private val item = TaskListItemDraft(listId = 5, title = "Item")

    init {
        every { session.state } returns MutableStateFlow(SessionState.Authenticated(AuthUser(7, "Tester", "test@example.com")))
        every { session.generation } returns current.sessionGeneration
        every { access.state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
        every { access.generation } returns current.accessGeneration
    }

    @Test fun `all writes reject replaced account environment session and access before dispatch`() =
        runTest {
            listOf(
                current.copy(accountId = 8),
                current.copy(sessionGeneration = 1),
                current.copy(accessGeneration = 2),
                current.copy(environment = "staging"),
            ).forEach { owner ->
                assertTrue(repository.saveList(owner, 1, draft) is Outcome.Failure)
                assertTrue(repository.saveItem(owner, 1, item) is Outcome.Failure)
                assertTrue(repository.archiveList(owner, 1, 5) is Outcome.Failure)
                assertTrue(repository.archiveItem(owner, 1, 5, 50) is Outcome.Failure)
                assertTrue(repository.setCompleted(owner, 1, 5, 50, true) is Outcome.Failure)
                assertTrue(repository.convert(owner, ListItemConversion(1, 5, 50, 9, "Open")) is Outcome.Failure)
            }
            coVerify { api wasNot Called }
        }

    @Test fun `confirmed create edit toggle and conversion never enumerate complete lists or items`() =
        runTest {
            coEvery { api.createList(1, draft) } returns TaskList(5, 1, "List")
            coEvery { api.updateList(1, 5, draft.copy(id = 5)) } returns TaskList(5, 1, "List")
            coEvery { api.createListItem(1, 5, item) } returns TaskListItem(50, 5, "Item")
            coEvery { api.updateListItem(1, 5, 50, item.copy(id = 50)) } returns TaskListItem(50, 5, "Item")
            coEvery { api.toggleListItem(1, 5, 50, ToggleItemRequest(true)) } returns TaskListItem(50, 5, "Item", isCompleted = true)
            coEvery { api.convertListItem(1, 5, 50, any()) } returns KanbanTask(60, 9, "Item", category = "Open")
            assertTrue(repository.saveList(current, 1, draft) is Outcome.Success)
            assertTrue(repository.saveList(current, 1, draft.copy(id = 5)) is Outcome.Success)
            assertTrue(repository.saveItem(current, 1, item) is Outcome.Success)
            assertTrue(repository.saveItem(current, 1, item.copy(id = 50)) is Outcome.Success)
            assertTrue(repository.setCompleted(current, 1, 5, 50, true) is Outcome.Success)
            assertTrue(repository.convert(current, ListItemConversion(1, 5, 50, 9, "Open")) is Outcome.Success)
            coVerify(exactly = 1) { api.toggleListItem(1, 5, 50, ToggleItemRequest(true)) }
            coVerify(exactly = 0) { api.listCatalogPage(any(), any(), any(), 100, null, "all", true) }
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    @Test fun `archive checks HTTP status instead of treating unsuccessful unit response as success`() =
        runTest {
            coEvery { api.deleteList(1, 5) } returns Response.error(403, "{}".toResponseBody())
            coEvery { api.deleteListItem(1, 5, 50) } returns Response.error(503, "{}".toResponseBody())
            assertTrue(repository.archiveList(current, 1, 5) is Outcome.Failure)
            assertTrue(repository.archiveItem(current, 1, 5, 50) is Outcome.Failure)
            coVerify(exactly = 1) { api.deleteList(1, 5) }
            coVerify(exactly = 1) { api.deleteListItem(1, 5, 50) }
        }

    @Test fun `confirmed archive succeeds without dependent cache refresh`() =
        runTest {
            coEvery { api.deleteList(1, 5) } returns Response.success(Unit)
            coEvery { api.deleteListItem(1, 5, 50) } returns Response.success(Unit)
            assertTrue(repository.archiveList(current, 1, 5) is Outcome.Success)
            assertTrue(repository.archiveItem(current, 1, 5, 50) is Outcome.Success)
            coVerify(exactly = 0) { api.listCatalogPage(any(), any(), any(), 100, null, "all", true) }
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }

    @Test fun `late mutation response cannot publish after same account session replacement`() =
        runTest {
            coEvery { api.createList(1, draft) } coAnswers {
                every { session.generation } returns current.sessionGeneration + 1
                TaskList(5, 1, "List")
            }
            assertTrue(repository.saveList(current, 1, draft) is Outcome.Failure)
            coVerify(exactly = 1) { api.createList(1, draft) }
        }
}
