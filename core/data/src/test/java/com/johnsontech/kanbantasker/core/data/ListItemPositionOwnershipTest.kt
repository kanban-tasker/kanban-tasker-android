package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.ListItemMove
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TaskListItem
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test

class ListItemPositionOwnershipTest {
    private val current = CollectionOwner("development", 7, 2, 3)
    private val session = mockk<SessionRepository>()
    private val access = mockk<AccessRepository>()
    private val api = mockk<KanbanApiService>()
    private val environment = EnvironmentConfig("development", "http://localhost/", "http://localhost/", "test", "test", false)
    private val support = RepositorySupport(session, access, environment, NetworkErrorMapper())
    private val repository = DefaultListItemPositionRepository(api, support)

    init {
        every { session.state } returns MutableStateFlow(SessionState.Authenticated(AuthUser(7, "Tester", "test@example.com")))
        every { session.generation } returns current.sessionGeneration
        every { access.state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
        every { access.generation } returns current.accessGeneration
    }

    @Test fun `old page authority cannot dispatch movement against a replacement owner`() =
        runTest {
            listOf(
                current.copy(accountId = 8),
                current.copy(sessionGeneration = 1),
                current.copy(accessGeneration = 2),
                current.copy(environment = "staging"),
            ).forEach {
                assertTrue(repository.step(it, ListItemMove(1, 5, 50, 1, "revision")) is Outcome.Failure)
            }
            coVerify(exactly = 0) { api.pagingCapabilities() }
            coVerify(exactly = 0) { api.stepListItem(any(), any(), any(), any()) }
        }

    @Test fun `current page authority performs one fenced movement without eager reload`() =
        runTest {
            coEvery { api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, listOf("list-item-position", "list-item-step"))
            coEvery { api.stepListItem(any(), any(), any(), any()) } returns TaskListItem(50, 5, "Moved")
            assertTrue(repository.step(current, ListItemMove(1, 5, 50, 1, "revision")) is Outcome.Success)
            coVerify(exactly = 1) { api.stepListItem(any(), any(), any(), any()) }
            coVerify(exactly = 0) { api.listItems(any(), any()) }
        }
}
