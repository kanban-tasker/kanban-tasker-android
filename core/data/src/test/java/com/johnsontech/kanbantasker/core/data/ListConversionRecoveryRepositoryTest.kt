package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.ListConversionRecoveryStore
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.ListConversionRecovery
import com.johnsontech.kanbantasker.core.model.ListItemConversion
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.ListConversionOperationWire
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ListConversionRecoveryRepositoryTest {
    @Test fun `failed preparation cannot dispatch and lost response retains exactly one identity`() =
        runTest {
            val fixture = Fixture()
            fixture.storageFailure = true
            assertTrue(fixture.repository.submit(fixture.owner, conversion) is Outcome.Failure)
            coVerify(exactly = 0) { fixture.api.convertListItem(any(), any(), any(), any()) }
            fixture.storageFailure = false
            coEvery { fixture.api.convertListItem(any(), any(), any(), any()) } coAnswers {
                val marker = requireNotNull(fixture.marker)
                assertEquals(marker.operationId, arg<com.johnsontech.kanbantasker.core.network.ConvertListItemRequest>(3).operationId)
                assertEquals(5, arg<com.johnsontech.kanbantasker.core.network.ConvertListItemRequest>(3).expectedColumnId)
                throw IOException("Response was lost")
            }
            assertTrue(fixture.repository.submit(fixture.owner, conversion) is Outcome.Failure)
            val first = requireNotNull(fixture.marker)
            assertTrue(fixture.repository.submit(fixture.owner, conversion) is Outcome.Failure)
            assertEquals(first, fixture.marker)
            coVerify(exactly = 1) { fixture.api.convertListItem(any(), any(), any(), any()) }
        }

    @Test fun `same account reauthentication recovers by status without another write`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.convertListItem(any(), any(), any(), any()) } throws IOException("Lost")
            fixture.repository.submit(fixture.owner, conversion)
            val marker = requireNotNull(fixture.marker)
            val renewed = fixture.owner.copy(sessionGeneration = 3)
            every { fixture.session.generation } returns 3
            coEvery { fixture.api.listConversionOperation(1, 2, 3, marker.operationId) } returns
                ListConversionOperationWire(marker.operationId, "completed", 99)
            assertTrue(fixture.repository.status(renewed, marker) is Outcome.Success)
            assertNull(fixture.marker)
            coVerify(exactly = 1) { fixture.api.convertListItem(any(), any(), any(), any()) }
        }

    @Test fun `absent expired unavailable and mismatched receipts never remove unknown recovery`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.convertListItem(any(), any(), any(), any()) } throws IOException("Lost")
            fixture.repository.submit(fixture.owner, conversion)
            val marker = requireNotNull(fixture.marker)
            listOf("notFound", "expired", "resultUnavailable").forEach { outcome ->
                coEvery { fixture.api.listConversionOperation(1, 2, 3, marker.operationId) } returns
                    ListConversionOperationWire(marker.operationId, outcome)
                assertTrue(fixture.repository.status(fixture.owner, marker) is Outcome.Success)
                assertEquals(marker, fixture.marker)
            }
            coEvery { fixture.api.listConversionOperation(1, 2, 3, marker.operationId) } returns
                ListConversionOperationWire("other", "completed", 99)
            assertTrue(fixture.repository.status(fixture.owner, marker) is Outcome.Failure)
            assertNotNull(fixture.marker)
        }

    @Test fun `old owners cannot write or inspect receipts and unsupported server never prepares`() =
        runTest {
            val fixture = Fixture()
            assertTrue(fixture.repository.submit(fixture.owner.copy(accountId = 8), conversion) is Outcome.Failure)
            assertTrue(fixture.repository.pending(fixture.owner.copy(sessionGeneration = 1), 1, 2, 3) is Outcome.Failure)
            coEvery { fixture.api.pagingCapabilities() } returns PagingCapabilitiesWire(1, 50, 100, emptyList())
            assertTrue(fixture.repository.submit(fixture.owner, conversion) is Outcome.Failure)
            assertNull(fixture.marker)
            coVerify(exactly = 0) { fixture.store.prepare(any()) }
            coVerify(exactly = 0) { fixture.api.convertListItem(any(), any(), any(), any()) }
        }

    @Test fun `confirmed response resolves marker even when a later read refresh would fail`() =
        runTest {
            val fixture = Fixture()
            assertTrue(fixture.repository.submit(fixture.owner, conversion) is Outcome.Success)
            assertNull(fixture.marker)
            coVerify(exactly = 0) { fixture.api.listCatalogPage(any(), any(), any(), 100, null, "all", true) }
        }

    @Test fun `failed acknowledgement keeps marker and completed status can finish without another post`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.store.resolve(any()) } throws IOException("Disk unavailable")
            assertTrue(fixture.repository.submit(fixture.owner, conversion) is Outcome.Failure)
            val marker = requireNotNull(fixture.marker)
            assertTrue(fixture.repository.submit(fixture.owner, conversion) is Outcome.Failure)
            coVerify(exactly = 1) { fixture.api.convertListItem(any(), any(), any(), any()) }
            coEvery { fixture.api.listConversionOperation(1, 2, 3, marker.operationId) } returns
                ListConversionOperationWire(marker.operationId, "completed", 99)
            assertTrue(fixture.repository.status(fixture.owner, marker) is Outcome.Failure)
            assertEquals(marker, fixture.marker)
            coEvery { fixture.store.resolve(marker) } answers { fixture.marker = null }
            assertTrue(fixture.repository.status(fixture.owner, marker) is Outcome.Success)
            assertNull(fixture.marker)
            coVerify(exactly = 1) { fixture.api.convertListItem(any(), any(), any(), any()) }
        }

    @Test fun `replacement authority before completed response cannot acknowledge recovery`() =
        runTest {
            val fixture = Fixture()
            coEvery { fixture.api.convertListItem(any(), any(), any(), any()) } throws IOException("Lost")
            fixture.repository.submit(fixture.owner, conversion)
            val marker = requireNotNull(fixture.marker)
            coEvery { fixture.api.listConversionOperation(1, 2, 3, marker.operationId) } coAnswers {
                every { fixture.session.generation } returns 9
                ListConversionOperationWire(marker.operationId, "completed", 99)
            }
            assertTrue(fixture.repository.status(fixture.owner, marker) is Outcome.Failure)
            assertEquals(marker, fixture.marker)
            coVerify(exactly = 0) { fixture.store.resolve(any()) }
        }

    private class Fixture {
        val owner = CollectionOwner("development", 7, 2, 3)
        val session = mockk<SessionRepository>()
        val access = mockk<AccessRepository>()
        val api = mockk<KanbanApiService>()
        val store = mockk<ListConversionRecoveryStore>()
        val environment = EnvironmentConfig("development", "https://api.test", "https://web.test", "test", "test", false)
        var marker: ListConversionRecovery? = null
        var storageFailure = false
        val repository: DefaultListConversionRepository

        init {
            every { session.state } returns MutableStateFlow(SessionState.Authenticated(AuthUser(7, "Tester", "test@example.com")))
            every { session.generation } returns owner.sessionGeneration
            every { access.state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
            every { access.generation } returns owner.accessGeneration
            coEvery { api.pagingCapabilities() } returns
                PagingCapabilitiesWire(
                    1,
                    50,
                    100,
                    listOf("list-item-exact-conversion", "list-item-conversion-recovery"),
                )
            coEvery { store.read(any(), any(), any()) } answers { listOfNotNull(marker) }
            coEvery { store.prepare(any()) } answers {
                check(!storageFailure && marker == null)
                marker = firstArg()
            }
            coEvery { store.resolve(any()) } answers { if (marker == firstArg<ListConversionRecovery>()) marker = null }
            coEvery { api.convertListItem(any(), any(), any(), any()) } returns KanbanTask(99, 4, "Task", category = "Current name")
            repository =
                DefaultListConversionRepository(
                    api,
                    RepositorySupport(session, access, environment, NetworkErrorMapper()),
                    store,
                    environment,
                )
        }
    }

    private companion object {
        val conversion = ListItemConversion(1, 2, 3, 4, "Old advisory name", expectedColumnId = 5)
    }
}
