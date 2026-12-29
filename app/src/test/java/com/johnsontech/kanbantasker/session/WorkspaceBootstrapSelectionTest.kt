package com.johnsontech.kanbantasker.session

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WorkspaceBootstrapSelectionTest {
    private val repository = mockk<WorkspaceRepository>()
    private val catalog = mockk<WorkspaceCatalogRepository>()
    private val initialOwner = CollectionOwner("local", 1, 1, 1)
    private val owner = MutableStateFlow<CollectionOwner?>(initialOwner)
    private val selected = MutableStateFlow<Int?>(null)
    private val bootstrap = WorkspaceBootstrapper(repository, catalog)

    init {
        every { catalog.collectionOwner } returns owner
        every { repository.selectedWorkspaceId } returns selected
        coEvery { repository.selectOwned(any(), any()) } returns Outcome.Success(Unit)
        coEvery { repository.ensureDefaultWorkspace(any()) } returns Outcome.Success(Workspace(99, "Created"))
    }

    @Test fun `retained workspace reads exact metadata without full catalog`() =
        runTest {
            selected.value = 80
            coEvery { catalog.metadata(80, initialOwner) } returns Outcome.Success(Workspace(80, "Remote"))
            assertTrue(bootstrap.prepare() is Outcome.Success)
            coVerify(exactly = 1) { repository.selectOwned(owner.value!!, 80) }
            coVerify(exactly = 0) { catalog.page(any(), any()) }
            coVerify(exactly = 0) { repository.refresh() }
            coVerify(exactly = 0) { repository.create(any()) }
        }

    @Test fun `one active page selects first item without traversing rest`() =
        runTest {
            page(listOf(Workspace(80, "First")), 500, "next")
            assertTrue(bootstrap.prepare() is Outcome.Success)
            coVerify(exactly = 1) { catalog.page(any(), initialOwner) }
            coVerify(exactly = 1) { repository.selectOwned(owner.value!!, 80) }
            coVerify(exactly = 0) { repository.refresh() }
        }

    @Test fun `empty partial missing-count or cursor page cannot create default`() =
        runTest {
            listOf(500 to null, null to null, 0 to "next").forEach { (count, cursor) ->
                page(emptyList(), count, cursor)
                assertTrue(bootstrap.prepare() is Outcome.Failure)
            }
            coVerify(exactly = 0) { repository.ensureDefaultWorkspace(any()) }
            coVerify(exactly = 0) { repository.selectOwned(any(), any()) }
        }

    @Test fun `only authoritative empty catalog creates and widget mode never creates`() =
        runTest {
            page(emptyList(), 0, null)
            assertTrue(bootstrap.prepare(allowCreate = false) is Outcome.Failure)
            coVerify(exactly = 0) { repository.ensureDefaultWorkspace(any()) }
            assertTrue(bootstrap.prepare() is Outcome.Success)
            coVerify(exactly = 1) { repository.ensureDefaultWorkspace(owner.value!!) }
            coVerify(exactly = 1) { repository.selectOwned(owner.value!!, 99) }
        }

    @Test fun `authorization failure never falls back to another catalog`() =
        runTest {
            selected.value = 80
            coEvery { catalog.metadata(80, initialOwner) } returns Outcome.Failure(AppError.Access("Denied"))
            assertTrue(bootstrap.prepare() is Outcome.Failure)
            coVerify(exactly = 0) { catalog.page(any(), any()) }
            coVerify(exactly = 0) { repository.selectOwned(any(), any()) }
        }

    @Test fun `replaced initiating session cannot read metadata or catalog at handoff`() =
        runTest {
            val selection = WorkspaceBootstrapSelection(repository, catalog)
            owner.value = initialOwner.copy(sessionGeneration = 2)
            for (id in listOf(80, null)) {
                selected.value = id
                val result = selection.prepare(initialOwner, allowCreate = true)
                assertTrue(result is Outcome.Failure && result.error is AppError.Authentication)
            }
            coVerify(exactly = 0) { catalog.metadata(any(), any()) }
            coVerify(exactly = 0) { catalog.page(any(), any()) }
            coVerify(exactly = 0) { repository.ensureDefaultWorkspace(any()) }
            coVerify(exactly = 0) { repository.selectOwned(any(), any()) }
        }

    @Test fun `missing retained metadata after account switch cannot fall back under new owner`() =
        runTest {
            selected.value = 80
            coEvery { catalog.metadata(80, initialOwner) } coAnswers {
                owner.value = initialOwner.copy(accountId = 2)
                Outcome.Failure(AppError.NotFound("Missing"))
            }
            val result = bootstrap.prepare()
            assertTrue(result is Outcome.Failure && result.error is AppError.Authentication)
            coVerify(exactly = 0) { catalog.page(any(), any()) }
            coVerify(exactly = 0) { repository.ensureDefaultWorkspace(any()) }
            coVerify(exactly = 0) { repository.selectOwned(any(), any()) }
        }

    @Test fun `late empty page from replaced sign-in cannot create or select`() =
        runTest {
            val pending = CompletableDeferred<Outcome<WorkspaceCatalogPage>>()
            coEvery { catalog.page(any(), initialOwner) } coAnswers { pending.await() }
            val loading = async { bootstrap.prepare() }
            runCurrent()
            owner.value = owner.value!!.copy(sessionGeneration = 2)
            pending.complete(Outcome.Success(WorkspaceCatalogPage(CollectionPage(emptyList(), null, "v1", 0), 0, 0)))
            assertTrue(loading.await() is Outcome.Failure)
            coVerify(exactly = 0) { repository.ensureDefaultWorkspace(any()) }
            coVerify(exactly = 0) { repository.selectOwned(any(), any()) }
        }

    @Test fun `selection handoff carries original owner even when sign-in changes at repository entry`() =
        runTest {
            page(listOf(Workspace(80, "First")), 500, "next")
            val initiatingOwner = owner.value!!
            coEvery { repository.selectOwned(any(), any()) } coAnswers {
                owner.value = initiatingOwner.copy(accountId = 2)
                org.junit.Assert.assertEquals(initiatingOwner, firstArg<CollectionOwner>())
                Outcome.Failure(AppError.Authentication("The owner was replaced."))
            }
            assertTrue(bootstrap.prepare() is Outcome.Failure)
            coVerify(exactly = 0) { repository.select(any()) }
        }

    @Test fun `creation handoff carries original generation and never retries under replacement`() =
        runTest {
            page(emptyList(), 0, null)
            val initiatingOwner = owner.value!!
            coEvery { repository.ensureDefaultWorkspace(any()) } coAnswers {
                owner.value = initiatingOwner.copy(sessionGeneration = 2)
                org.junit.Assert.assertEquals(initiatingOwner, firstArg<CollectionOwner>())
                Outcome.Failure(AppError.Authentication("The owner was replaced."))
            }
            assertTrue(bootstrap.prepare() is Outcome.Failure)
            coVerify(exactly = 1) { repository.ensureDefaultWorkspace(initiatingOwner) }
            coVerify(exactly = 0) { repository.create(any()) }
            coVerify(exactly = 0) { repository.selectOwned(any(), any()) }
        }

    @Test fun `app and widget preparations cannot supersede each other's selection`() =
        runTest {
            page(listOf(Workspace(80, "First")), 1, null)
            val release = CompletableDeferred<Unit>()
            coEvery { repository.selectOwned(any(), any()) } coAnswers {
                release.await()
                selected.value = 80
                Outcome.Success(Unit)
            }
            coEvery { catalog.metadata(80, initialOwner) } returns Outcome.Success(Workspace(80, "First"))

            val app = async { bootstrap.prepare() }
            runCurrent()
            val widget = async { bootstrap.prepare(allowCreate = false) }
            runCurrent()

            coVerify(exactly = 1) { repository.selectOwned(any(), any()) }
            release.complete(Unit)
            assertTrue(app.await() is Outcome.Success)
            assertTrue(widget.await() is Outcome.Success)
            coVerify(exactly = 2) { repository.selectOwned(owner.value!!, 80) }
        }

    @Test fun `queued preparation cannot adopt a replacement account`() =
        runTest {
            page(listOf(Workspace(80, "First")), 1, null)
            val release = CompletableDeferred<Unit>()
            val initiatingOwner = requireNotNull(owner.value)
            coEvery { repository.selectOwned(any(), any()) } coAnswers {
                release.await()
                Outcome.Failure(AppError.Authentication("The owner changed."))
            }
            val app = async { bootstrap.prepare() }
            runCurrent()
            val widget = async { bootstrap.prepare(allowCreate = false) }
            runCurrent()

            owner.value = initiatingOwner.copy(accountId = 2)
            release.complete(Unit)
            assertTrue(app.await() is Outcome.Failure)
            val failed = widget.await() as Outcome.Failure
            assertTrue(failed.error is AppError.Authentication)
            assertEquals(2, owner.value?.accountId)
            coVerify(exactly = 1) { catalog.page(any(), initialOwner) }
            coVerify(exactly = 1) { repository.selectOwned(initiatingOwner, 80) }
        }

    @Test fun `cancelled preparation releases the shared selection gate`() =
        runTest {
            page(listOf(Workspace(80, "First")), 1, null)
            val pending = CompletableDeferred<Unit>()
            coEvery { repository.selectOwned(any(), any()) } coAnswers {
                pending.await()
                Outcome.Success(Unit)
            }
            val cancelled = async { bootstrap.prepare() }
            runCurrent()
            cancelled.cancelAndJoin()

            coEvery { repository.selectOwned(any(), any()) } returns Outcome.Success(Unit)
            assertTrue(bootstrap.prepare(allowCreate = false) is Outcome.Success)
            coVerify(exactly = 2) { repository.selectOwned(owner.value!!, 80) }
        }

    @Test fun `real bootstrap failures remain failures and release the gate for retry`() =
        runTest {
            val unavailable = Outcome.Failure(AppError.Network("Unavailable"))
            coEvery { catalog.page(any(), initialOwner) } returns unavailable
            assertEquals(unavailable, bootstrap.prepare())
            coVerify(exactly = 0) { repository.selectOwned(any(), any()) }

            page(listOf(Workspace(80, "First")), 1, null)
            assertTrue(bootstrap.prepare() is Outcome.Success)
        }

    private fun page(
        items: List<Workspace>,
        total: Int?,
        cursor: String?,
    ) {
        coEvery { catalog.page(any(), initialOwner) } returns
            Outcome.Success(WorkspaceCatalogPage(CollectionPage(items, cursor, "v1", total), total, 0))
    }
}
