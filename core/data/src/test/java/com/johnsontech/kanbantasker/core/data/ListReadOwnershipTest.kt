package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListCardPageQuery
import com.johnsontech.kanbantasker.core.model.ListItemPageQuery
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.Called
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class ListReadOwnershipTest {
    private val current = CollectionOwner("development", 7, 2, 3)
    private val session = mockk<SessionRepository>()
    private val access = mockk<AccessRepository>()
    private val source = mockk<WorkspaceCatalogRepository>()
    private val api = mockk<KanbanApiService>()
    private val environment = EnvironmentConfig("development", "http://localhost/", "http://localhost/", "test", "test", false)
    private val repository: DefaultListReadRepository

    init {
        every { session.state } returns MutableStateFlow(SessionState.Authenticated(AuthUser(7, "Tester", "test@example.com")))
        every { session.generation } returns current.sessionGeneration
        every { access.state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
        every { access.generation } returns current.accessGeneration
        every { source.collectionOwner } returns MutableStateFlow(current)
        repository = DefaultListReadRepository(source, api, RepositorySupport(session, access, environment, NetworkErrorMapper()))
    }

    @Test fun `old query authority cannot dispatch any read under a replacement owner`() =
        runTest {
            listOf(
                current.copy(accountId = 8),
                current.copy(sessionGeneration = 1),
                current.copy(accessGeneration = 2),
                current.copy(environment = "staging"),
            ).forEach { owner ->
                assertTrue(repository.cards(owner, ListCardPageQuery(1), "old cursor") is Outcome.Failure)
                assertTrue(repository.lists(owner, 1, "private query", null, null) is Outcome.Failure)
                assertTrue(repository.metadata(owner, 1, 5) is Outcome.Failure)
                assertTrue(repository.items(owner, ListItemPageQuery(1, 5), "old cursor") is Outcome.Failure)
                assertTrue(repository.item(owner, 1, 5, 50) is Outcome.Failure)
            }
            coVerify { api wasNot Called }
        }

    @Test fun `matching detail authority dispatches once while late replacement cannot publish`() =
        runTest {
            coEvery { api.listItemDetail(1, 5, 50) } returns TaskListItem(50, 5, "Item", workspaceId = 1)
            assertTrue(repository.item(current, 1, 5, 50) is Outcome.Success)
            coEvery { api.listItemDetail(1, 5, 50) } coAnswers {
                every { session.generation } returns current.sessionGeneration + 1
                TaskListItem(50, 5, "Item", workspaceId = 1)
            }
            assertTrue(repository.item(current, 1, 5, 50) is Outcome.Failure)
            coVerify(exactly = 2) { api.listItemDetail(1, 5, 50) }
        }
}
