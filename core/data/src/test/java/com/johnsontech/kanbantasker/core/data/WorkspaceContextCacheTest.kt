package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.database.CacheScope
import com.johnsontech.kanbantasker.core.database.CachedDocumentType
import com.johnsontech.kanbantasker.core.database.DocumentCache
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.PagingCapabilitiesWire
import com.johnsontech.kanbantasker.core.network.WorkspaceCountsWire
import com.johnsontech.kanbantasker.core.network.WorkspacePageWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class WorkspaceContextCacheTest {
    @Test fun `transient refresh failure retains selected metadata while access and account gates hide it`() =
        runTest {
            val fixture = Fixture()
            val emissions = mutableListOf<List<Workspace>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.repository.workspaces.collect { emissions += it } }
            assertTrue(fixture.repository.select(19000) is Outcome.Success)
            runCurrent()
            assertEquals(listOf(Workspace(19000, "Retained")), emissions.last())
            coEvery { fixture.api.workspace(19000) } throws IOException("Disconnected")
            assertTrue(fixture.repository.refresh() is Outcome.Failure)
            assertEquals(listOf(Workspace(19000, "Retained")), emissions.last())
            fixture.accessState.value = AccessState.Unavailable("Unavailable")
            runCurrent()
            assertTrue(emissions.last().isEmpty())
            fixture.accessState.value = AccessState.Granted(BillingOverview())
            fixture.sessionState.value = SessionState.Authenticated(AuthUser(8, "Other", "other@example.com"))
            runCurrent()
            assertTrue(emissions.last().isEmpty())
            verify(exactly = 0) { fixture.cache.observe(any(), any(), Workspace.serializer()) }
            coVerify(exactly = 0) { fixture.cache.replace(any(), any(), any<List<Workspace>>(), Workspace.serializer(), any()) }
        }

    @Test fun `late refresh cannot overwrite newer selection or publish after account replacement`() =
        runTest {
            val fixture = Fixture()
            assertTrue(fixture.repository.select(19000) is Outcome.Success)
            val pending = CompletableDeferred<Workspace>()
            coEvery { fixture.api.workspace(19000) } coAnswers { pending.await() }
            val refresh = async { fixture.repository.refresh() }
            runCurrent()
            coEvery { fixture.api.workspace(20000) } returns Workspace(20000, "Newer")
            assertTrue(fixture.repository.select(20000) is Outcome.Success)
            pending.complete(Workspace(19000, "Updated old selection"))
            assertTrue(refresh.await() is Outcome.Success)
            assertEquals(20000, fixture.repository.selectedWorkspaceId.value)
            val replaced = CompletableDeferred<Workspace>()
            coEvery { fixture.api.workspace(20000) } coAnswers { replaced.await() }
            val oldOwner = async { fixture.repository.refresh() }
            runCurrent()
            fixture.sessionState.value = SessionState.Authenticated(AuthUser(8, "Other", "other@example.com"))
            replaced.complete(Workspace(20000, "Must not publish"))
            assertTrue(oldOwner.await() is Outcome.Failure)
            coVerify(exactly = 0) { fixture.cache.put(any(), any(), Workspace(20000, "Must not publish"), Workspace.serializer(), any()) }
        }

    @Test fun `current forbidden or Billing-denied detail withdraws Granted cached context without deleting history or falling back`() =
        runTest {
            for (status in listOf(403, 402)) {
                val fixture = Fixture(900)
                val emissions = mutableListOf<List<Workspace>>()
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    fixture.repository.workspaces.collect { emissions += it }
                }
                assertTrue(fixture.repository.select(900) is Outcome.Success)
                runCurrent()
                assertEquals(900, emissions.last().single().id)
                coEvery { fixture.api.workspace(900) } throws http(status)
                assertTrue(fixture.repository.refresh() is Outcome.Failure)
                runCurrent()
                assertNull(fixture.repository.selectedWorkspaceId.value)
                assertTrue(emissions.last().isEmpty())
                assertTrue(fixture.accessState.value is AccessState.Granted)
                coVerify(exactly = 0) { fixture.api.workspaces(any()) }
                coVerify(exactly = 0) { fixture.api.workspacesPage(any()) }
                coVerify(exactly = 0) { fixture.cache.clear(any(), any()) }
                coVerify(exactly = 0) { fixture.cache.replace(any(), any(), any<List<Workspace>>(), Workspace.serializer(), any()) }
            }
        }

    @Test fun `network and server unavailability retain existing cached selected context`() =
        runTest {
            for (failure in listOf(http(500), http(503), IOException("Disconnected"))) {
                val fixture = Fixture(900)
                val emissions = mutableListOf<List<Workspace>>()
                backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    fixture.repository.workspaces.collect { emissions += it }
                }
                assertTrue(fixture.repository.select(900) is Outcome.Success)
                runCurrent()
                coEvery { fixture.api.workspace(900) } throws failure
                assertTrue(fixture.repository.refresh() is Outcome.Failure)
                assertEquals(900, fixture.repository.selectedWorkspaceId.value)
                assertEquals(900, emissions.last().single().id)
            }
        }

    @Test fun `late denied refresh cannot clear newer different-ID or same-ID exact selection`() =
        runTest {
            for (replacement in listOf(900, 901)) {
                val fixture = Fixture(900)
                assertTrue(fixture.repository.select(900) is Outcome.Success)
                val release = CompletableDeferred<Unit>()
                coEvery { fixture.api.workspace(900) } coAnswers {
                    release.await()
                    throw http(403)
                }
                val old = async { fixture.repository.refresh() }
                runCurrent()
                val newer = Workspace(replacement, "Revalidated")
                coEvery { fixture.api.workspace(replacement) } returns newer
                assertTrue(fixture.repository.select(replacement) is Outcome.Success)
                release.complete(Unit)
                assertTrue(old.await() is Outcome.Failure)
                assertEquals(replacement, fixture.repository.selectedWorkspaceId.value)
                coVerify(exactly = 1) {
                    fixture.cache.put(any(), CachedDocumentType.WORKSPACE, newer, Workspace.serializer(), replacement.toString())
                }
            }
        }

    @Test fun `late denied refresh cannot clear a replacement account selection`() =
        runTest {
            val fixture = Fixture(900)
            assertTrue(fixture.repository.select(900) is Outcome.Success)
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.api.workspace(900) } coAnswers {
                release.await()
                throw http(402)
            }
            val old = async { fixture.repository.refresh() }
            runCurrent()
            fixture.sessionState.value = SessionState.Authenticated(AuthUser(8, "Other", "other@example.com"))
            coEvery { fixture.api.workspace(901) } returns Workspace(901, "Other account")
            assertTrue(fixture.repository.select(901) is Outcome.Success)
            release.complete(Unit)
            assertTrue(old.await() is Outcome.Failure)
            assertEquals(901, fixture.repository.selectedWorkspaceId.value)
        }

    @Test fun `validated missing selected detail withdraws old visible context even when bounded fallback is offline`() =
        runTest {
            val fixture = Fixture(900)
            val emissions = mutableListOf<List<Workspace>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { fixture.repository.workspaces.collect { emissions += it } }
            assertTrue(fixture.repository.select(900) is Outcome.Success)
            runCurrent()
            coEvery { fixture.api.workspace(900) } throws http(404)
            coEvery { fixture.api.pagingCapabilities() } throws IOException("Fallback disconnected")
            assertTrue(fixture.repository.refresh() is Outcome.Failure)
            runCurrent()
            assertNull(fixture.repository.selectedWorkspaceId.value)
            assertTrue(emissions.last().isEmpty())
            coVerify(exactly = 0) { fixture.cache.clear(any(), any()) }
            coVerify(exactly = 0) { fixture.api.workspaces(any()) }
        }

    @Test fun `validated missing selected detail still recovers existing first-active default through one bounded page`() =
        runTest {
            val fixture = Fixture(900)
            assertTrue(fixture.repository.select(900) is Outcome.Success)
            coEvery { fixture.api.workspace(900) } throws http(404)
            coEvery { fixture.api.pagingCapabilities() } returns capabilities()
            val default = Workspace(902, "Default")
            fixture.defaultPage(default)
            val result = fixture.repository.refresh()
            assertEquals(Outcome.Success(listOf(default)), result)
            assertEquals(902, fixture.repository.selectedWorkspaceId.value)
            coVerify(exactly = 1) { fixture.api.workspacesPage(mapOf("query" to "", "archive" to "active", "pageSize" to "50")) }
            coVerify(exactly = 1) { fixture.cache.put(any(), CachedDocumentType.WORKSPACE, default, Workspace.serializer(), "902") }
        }

    @Test fun `pending missing-context default read cannot replace newer same-ID different-ID or account choice`() =
        runTest {
            for (replacement in listOf(900 to 7, 901 to 7, 901 to 8)) {
                val fixture = Fixture(900)
                assertTrue(fixture.repository.select(900) is Outcome.Success)
                coEvery { fixture.api.workspace(900) } throws http(404)
                val release = CompletableDeferred<PagingCapabilitiesWire>()
                coEvery { fixture.api.pagingCapabilities() } coAnswers { release.await() }
                val default = Workspace(902, "Old default")
                fixture.defaultPage(default)
                val old = async { fixture.repository.refresh() }
                runCurrent()
                assertNull(fixture.repository.selectedWorkspaceId.value)
                if (replacement.second == 8) {
                    fixture.sessionState.value = SessionState.Authenticated(AuthUser(8, "Other", "other@example.com"))
                }
                coEvery { fixture.api.workspace(replacement.first) } returns Workspace(replacement.first, "Newer")
                assertTrue(fixture.repository.select(replacement.first) is Outcome.Success)
                release.complete(capabilities())
                old.await()
                assertEquals(replacement.first, fixture.repository.selectedWorkspaceId.value)
                coVerify(exactly = 0) { fixture.cache.put(any(), CachedDocumentType.WORKSPACE, default, Workspace.serializer(), "902") }
            }
        }

    @Test fun `denied reselect of current context withdraws it for exact and owner-pinned requests`() =
        runTest {
            for (status in listOf(402, 403, 404)) {
                for (pinned in listOf(false, true)) {
                    val fixture = Fixture(900)
                    val emissions = mutableListOf<List<Workspace>>()
                    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                        fixture.repository.workspaces.collect { emissions += it }
                    }
                    assertTrue(fixture.repository.select(900) is Outcome.Success)
                    runCurrent()
                    coEvery { fixture.api.workspace(900) } throws http(status)
                    val result = if (pinned) fixture.repository.selectOwned(owner(), 900) else fixture.repository.select(900)
                    assertTrue(result is Outcome.Failure)
                    runCurrent()
                    assertNull(fixture.repository.selectedWorkspaceId.value)
                    assertTrue(emissions.last().isEmpty())
                    coVerify(exactly = 0) { fixture.cache.clear(any(), any()) }
                    coVerify(exactly = 0) { fixture.api.workspacesPage(any()) }
                }
            }
        }

    @Test fun `denied different target and transient same-target failure preserve valid selected context`() =
        runTest {
            for ((target, failure) in listOf(
                901 to http(402),
                901 to http(403),
                901 to http(404),
                900 to http(500),
                900 to IOException("Disconnected"),
            )) {
                val fixture = Fixture(900)
                assertTrue(fixture.repository.select(900) is Outcome.Success)
                coEvery { fixture.api.workspace(target) } throws failure
                assertTrue(fixture.repository.selectOwned(owner(), target) is Outcome.Failure)
                assertEquals(900, fixture.repository.selectedWorkspaceId.value)
            }
        }

    @Test fun `late denied same-target reselect cannot withdraw newer same-ID different-ID or account selection`() =
        runTest {
            for (status in listOf(402, 403, 404)) {
                for (replacement in listOf(900 to 7, 901 to 7, 900 to 8)) {
                    val fixture = Fixture(900)
                    assertTrue(fixture.repository.select(900) is Outcome.Success)
                    val release = CompletableDeferred<Unit>()
                    coEvery { fixture.api.workspace(900) } coAnswers {
                        release.await()
                        throw http(status)
                    }
                    val old = async { fixture.repository.selectOwned(owner(), 900) }
                    runCurrent()
                    if (replacement.second == 8) {
                        fixture.sessionState.value = SessionState.Authenticated(AuthUser(8, "Other", "other@example.com"))
                    }
                    val newer = Workspace(replacement.first, "Revalidated")
                    coEvery { fixture.api.workspace(replacement.first) } returns newer
                    assertTrue(fixture.repository.select(replacement.first) is Outcome.Success)
                    release.complete(Unit)
                    assertTrue(old.await() is Outcome.Failure)
                    assertEquals(replacement.first, fixture.repository.selectedWorkspaceId.value)
                    coVerify(exactly = 1) {
                        fixture.cache.put(any(), CachedDocumentType.WORKSPACE, newer, Workspace.serializer(), replacement.first.toString())
                    }
                }
            }
        }

    @Test fun `stale pinned chooser is rejected before request and cannot withdraw current context`() =
        runTest {
            val fixture = Fixture(900)
            assertTrue(fixture.repository.select(900) is Outcome.Success)
            assertTrue(fixture.repository.selectOwned(owner().copy(sessionGeneration = 2), 900) is Outcome.Failure)
            assertEquals(900, fixture.repository.selectedWorkspaceId.value)
            coVerify(exactly = 1) { fixture.api.workspace(900) }
        }

    private fun owner() = CollectionOwner("development", 7, 1, 1)

    private fun http(status: Int) = HttpException(Response.error<Unit>(status, "{}".toResponseBody()))

    private fun capabilities() = PagingCapabilitiesWire(1, 50, 100, listOf("workspaces"))

    private class Fixture(
        private val initialId: Int = 19000,
    ) {
        val sessionState = MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(7, "Tester", "tester@example.com")))
        val accessState = MutableStateFlow<AccessState>(AccessState.Granted(BillingOverview()))
        val api = mockk<KanbanApiService>()
        val cache = mockk<DocumentCache>(relaxed = true)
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
        private val environment = EnvironmentConfig("development", "http://10.0.2.2:5002/", "http://10.0.2.2:5173/", "test", "test", false)
        val repository =
            DefaultWorkspaceRepository(
                session,
                access,
                cache,
                api,
                RepositorySupport(session, access, environment, NetworkErrorMapper()),
                SessionWorkspaceSelection(),
            )

        init {
            coEvery { api.workspace(initialId) } returns Workspace(initialId, "Retained")
            every { cache.observeKey(any(), any(), Workspace.serializer(), any()) } answers {
                val values =
                    if (firstArg<CacheScope>().accountId == "7") {
                        listOf(Workspace(lastArg<String>().toInt(), "Retained"))
                    } else {
                        emptyList()
                    }
                MutableStateFlow(values)
            }
        }

        fun defaultPage(default: Workspace) {
            coEvery { api.workspacesPage(mapOf("query" to "", "archive" to "active", "pageSize" to "50")) } returns
                WorkspacePageWire(listOf(default), null, "v1", 1, WorkspaceCountsWire(1, 0))
        }
    }
}
