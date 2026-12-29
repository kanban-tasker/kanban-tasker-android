package com.johnsontech.kanbantasker.widget

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.TodayPageRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceCatalogRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.CollectionOwner
import com.johnsontech.kanbantasker.core.model.CollectionPage
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.TodayAgenda
import com.johnsontech.kanbantasker.core.model.TodayPageOrder
import com.johnsontech.kanbantasker.core.model.TodayPageQuery
import com.johnsontech.kanbantasker.core.model.TodayPageRead
import com.johnsontech.kanbantasker.core.model.TodayPageSummary
import com.johnsontech.kanbantasker.core.model.TodayTaskPageQuery
import com.johnsontech.kanbantasker.core.model.TodayWindowAnchors
import com.johnsontech.kanbantasker.core.model.WidgetTaskSummary
import com.johnsontech.kanbantasker.core.model.Workspace
import com.johnsontech.kanbantasker.core.model.WorkspaceCatalogPage
import com.johnsontech.kanbantasker.core.model.WorkspaceDeletionImpact
import com.johnsontech.kanbantasker.core.model.WorkspaceDraft
import com.johnsontech.kanbantasker.core.model.WorkspaceExportDownloadLink
import com.johnsontech.kanbantasker.core.model.WorkspaceExportJob
import com.johnsontech.kanbantasker.session.WorkspaceBootstrapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TodayWidgetRefresherTest {
    @Test
    fun `first placement starts both schedules and last removal stops only refresh work`() {
        val placement = mockk<TodayWidgetPlacement>()
        val scheduler = FakeWidgetScheduler()
        val gate = TodayWidgetRefreshGate(placement, scheduler)
        every { placement.isPlaced() } returns true
        gate.reconcilePlacement(refreshNow = true)
        assertTrue(scheduler.periodicScheduled)
        assertTrue(scheduler.refreshRequested)

        scheduler.scheduleExpiration(12_345L)
        every { placement.isPlaced() } returns false
        gate.reconcilePlacement(refreshNow = true)
        gate.requestRefresh()
        assertFalse(scheduler.periodicScheduled)
        assertFalse(scheduler.refreshRequested)
        assertEquals(12_345L, scheduler.expirationDeadline)
        assertFalse(scheduler.expirationCanceled)
    }

    @Test
    fun `stale scheduled refresh without a widget never restores a session or reads tasks`() =
        runTest {
            val placement = mockk<TodayWidgetPlacement>()
            val scheduler = FakeWidgetScheduler()
            val gate = TodayWidgetRefreshGate(placement, scheduler)
            scheduler.schedulePeriodicRefresh()
            every { placement.isPlaced() } returns false
            gate.reconcilePlacement(refreshNow = false)
            assertFalse(scheduler.periodicScheduled)
            assertEquals(null, gate.refreshIfPlaced { error("Must skip all authenticated work") })

            every { placement.isPlaced() } returns true
            gate.reconcilePlacement(refreshNow = false)
            assertTrue(scheduler.periodicScheduled)
            assertFalse(scheduler.refreshRequested)
            assertEquals(TodayWidgetRefreshResult.UPDATED, gate.refreshIfPlaced { TodayWidgetRefreshResult.UPDATED })
        }

    @Test
    fun `no widget still clears cached task data on lock and sign out`() =
        runTest {
            val placement = mockk<TodayWidgetPlacement>()
            every { placement.isPlaced() } returns false
            val scheduler = FakeWidgetScheduler()
            val writer = FakeWidgetStateWriter()
            val updater = FakeWidgetUpdater()
            val delivery = TodayWidgetDelivery(writer, updater, scheduler, placement)
            delivery.publishUnavailable()
            assertEquals("unavailable", writer.state)
            delivery.publishSignedOut()
            assertEquals("signed_out", writer.state)
            assertTrue(scheduler.expirationCanceled)
            assertEquals(0, updater.updates)
        }

    @Test
    fun `sign out during a widget read keeps the sign in message instead of a retry`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeWidgetSession(events)
            val agenda = mockk<TodayPageRepository>()
            coEvery { agenda.read(any(), any(), any()) } coAnswers {
                session.logout()
                Outcome.Success(TodayPageRead.Changed)
            }
            val writer = FakeWidgetStateWriter()
            val scheduler = FakeWidgetScheduler()
            val refresher =
                TodayWidgetRefresher(
                    session,
                    FakeWidgetAccess(events),
                    FakeWidgetWorkspaces(events),
                    agenda,
                    writer,
                    FakeWidgetUpdater(),
                    scheduler,
                )
            assertEquals(TodayWidgetRefreshResult.SIGNED_OUT, refresher.refresh())
            assertEquals("signed_out", writer.state)
            assertFalse(writer.availablePublished)
            assertTrue(scheduler.expirationCanceled)
            coVerify(exactly = 1) { agenda.read(any(), any(), any()) }
        }

    @Test
    fun `same-account reauthentication prevents widget retry and publication`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeWidgetSession(events)
            val agenda = mockk<TodayPageRepository>()
            coEvery { agenda.read(any(), any(), any()) } coAnswers {
                session.sessionGeneration++
                Outcome.Success(TodayPageRead.Changed)
            }
            val writer = FakeWidgetStateWriter()
            val refresher =
                TodayWidgetRefresher(
                    session,
                    FakeWidgetAccess(events),
                    FakeWidgetWorkspaces(events),
                    agenda,
                    writer,
                    FakeWidgetUpdater(),
                    FakeWidgetScheduler(),
                )
            assertEquals(TodayWidgetRefreshResult.RETRY, refresher.refresh())
            assertFalse(writer.availablePublished)
            coVerify(exactly = 1) { agenda.read(any(), any(), any()) }
        }

    @Test
    fun `modern widget preserves server order and complete counts without further pages`() =
        runTest {
            val events = mutableListOf<String>()
            val agenda = mockk<TodayPageRepository>()
            val tasks = (8 downTo 1).map { KanbanTask(it, 1, "Task $it", category = "Open", workspaceId = 7) }
            val summary = TodayPageSummary(emptyList(), emptyList(), emptyList(), 400, 800, "v1")
            coEvery { agenda.read(any(), any(), any()) } returns
                Outcome.Success(
                    TodayPageRead.Paged(
                        summary,
                        CollectionPage(tasks, "due-next", "v1", 400),
                        CollectionPage(tasks, "overdue-next", "v1", 800),
                    ),
                )
            val writer = FakeWidgetStateWriter()
            val refresher =
                TodayWidgetRefresher(
                    FakeWidgetSession(events),
                    FakeWidgetAccess(events),
                    FakeWidgetWorkspaces(events),
                    agenda,
                    writer,
                    FakeWidgetUpdater(),
                    FakeWidgetScheduler(),
                )
            assertEquals(TodayWidgetRefreshResult.UPDATED, refresher.refresh())
            assertEquals(400 to 800, writer.availableCounts)
            assertEquals(listOf(8, 7, 6, 5, 4), writer.taskSummaries.map { it.identity.taskId })
            coVerify(exactly = 0) { agenda.next(any(), any()) }
        }

    @Test
    fun `changing widget revision retries once and does not publish incomplete counts`() =
        runTest {
            val events = mutableListOf<String>()
            val agenda = mockk<TodayPageRepository>()
            coEvery { agenda.read(any(), any(), any()) } returns Outcome.Success(TodayPageRead.Changed)
            val writer = FakeWidgetStateWriter()
            val refresher =
                TodayWidgetRefresher(
                    FakeWidgetSession(events),
                    FakeWidgetAccess(events),
                    FakeWidgetWorkspaces(events),
                    agenda,
                    writer,
                    FakeWidgetUpdater(),
                    FakeWidgetScheduler(),
                )
            assertEquals(TodayWidgetRefreshResult.RETRY, refresher.refresh())
            assertFalse(writer.availablePublished)
            coVerify(exactly = 2) { agenda.read(any(), any(), any()) }
            coVerify(exactly = 0) { agenda.next(any(), any()) }
        }

    @Test
    fun `modern widget startup selects one authorized page without full workspace refresh`() =
        runTest {
            val events = mutableListOf<String>()
            val workspaces = FakeWidgetWorkspaces(events)
            val catalog = mockk<WorkspaceCatalogRepository>()
            val owner = CollectionOwner("local", 1, 1, 1)
            every { catalog.collectionOwner } returns MutableStateFlow(owner)
            coEvery { catalog.page(any(), owner) } returns
                Outcome.Success(
                    WorkspaceCatalogPage(CollectionPage(listOf(Workspace(7, "Primary")), "next", "v1", 500), 500, 0),
                )
            val refresher =
                TodayWidgetRefresher(
                    FakeWidgetSession(events),
                    FakeWidgetAccess(events),
                    workspaces,
                    FakeWidgetAgenda(events),
                    FakeWidgetStateWriter(),
                    FakeWidgetUpdater(),
                    FakeWidgetScheduler(),
                    WorkspaceBootstrapper(workspaces, catalog),
                )
            assertEquals(TodayWidgetRefreshResult.UPDATED, refresher.refresh())
            assertEquals(listOf("restore", "access", "agenda"), events)
            coVerify(exactly = 1) { catalog.page(any(), owner) }
        }

    @Test
    fun `refresh restores session and revalidates access before publishing content`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeWidgetSession(events)
            val access = FakeWidgetAccess(events)
            val workspaces = FakeWidgetWorkspaces(events)
            val agenda = FakeWidgetAgenda(events)
            val writer = FakeWidgetStateWriter()
            val updater = FakeWidgetUpdater()
            val scheduler = FakeWidgetScheduler()
            val refresher = TodayWidgetRefresher(session, access, workspaces, agenda, writer, updater, scheduler)

            val result = refresher.refresh()

            assertEquals(TodayWidgetRefreshResult.UPDATED, result)
            assertEquals(listOf("restore", "access", "workspaces", "agenda"), events)
            assertEquals(2 to 1, writer.availableCounts)
            assertEquals(listOf(3, 1, 2), writer.taskSummaries.map { it.identity.taskId })
            assertEquals(writer.deadline, scheduler.expirationDeadline)
            assertEquals(1, updater.updates)
        }

    @Test
    fun `denied access locks the widget without loading workspaces or agenda`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeWidgetSession(events)
            val access = FakeWidgetAccess(events).apply { denyAccess = true }
            val workspaces = FakeWidgetWorkspaces(events)
            val agenda = FakeWidgetAgenda(events)
            val writer = FakeWidgetStateWriter()
            val updater = FakeWidgetUpdater()
            val scheduler = FakeWidgetScheduler()
            val refresher = TodayWidgetRefresher(session, access, workspaces, agenda, writer, updater, scheduler)

            val result = refresher.refresh()

            assertEquals(TodayWidgetRefreshResult.LOCKED, result)
            assertEquals(listOf("restore", "access"), events)
            assertEquals("unavailable", writer.state)
            assertTrue(scheduler.expirationCanceled)
            assertEquals(1, updater.updates)
        }

    @Test
    fun `missing selected workspace keeps widget unavailable without requesting agenda`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeWidgetSession(events)
            val access = FakeWidgetAccess(events)
            val workspaces = FakeWidgetWorkspaces(events).apply { selectedWorkspaceAfterRefresh = null }
            val agenda = FakeWidgetAgenda(events)
            val writer = FakeWidgetStateWriter()
            val updater = FakeWidgetUpdater()
            val scheduler = FakeWidgetScheduler()
            val refresher = TodayWidgetRefresher(session, access, workspaces, agenda, writer, updater, scheduler)

            val result = refresher.refresh()

            assertEquals(TodayWidgetRefreshResult.RETRY, result)
            assertEquals(listOf("restore", "access", "workspaces"), events)
            assertEquals("unavailable", writer.state)
            assertFalse(writer.availablePublished)
            assertTrue(scheduler.expirationCanceled)
            assertEquals(1, updater.updates)
        }

    @Test
    fun `authority change during agenda load cannot publish the stale workspace result`() =
        runTest {
            val events = mutableListOf<String>()
            val session = FakeWidgetSession(events)
            val access = FakeWidgetAccess(events)
            val workspaces = FakeWidgetWorkspaces(events)
            val agenda =
                FakeWidgetAgenda(events).apply {
                    beforeResult = { workspaces.selected.value = 8 }
                }
            val writer = FakeWidgetStateWriter()
            val updater = FakeWidgetUpdater()
            val scheduler = FakeWidgetScheduler()
            val refresher = TodayWidgetRefresher(session, access, workspaces, agenda, writer, updater, scheduler)

            val result = refresher.refresh()

            assertEquals(TodayWidgetRefreshResult.RETRY, result)
            assertEquals("unavailable", writer.state)
            assertFalse(writer.availablePublished)
            assertTrue(scheduler.expirationCanceled)
        }

    @Test
    fun `widget snapshot deduplicates qualified tasks and keeps overdue precedence`() {
        val duplicate = KanbanTask(1, boardId = 3, title = "Duplicate", category = "Open", workspaceId = 7)
        val snapshot =
            widgetAgendaSnapshot(
                TodayAgenda(
                    dueToday = listOf(duplicate, duplicate, duplicate.copy(id = 2, title = "Due")),
                    overdue = listOf(duplicate, duplicate),
                ),
                selectedWorkspaceId = 7,
            )

        assertEquals(1, snapshot.dueToday)
        assertEquals(1, snapshot.overdue)
        assertEquals(listOf(1, 2), snapshot.tasks.map { it.identity.taskId })
    }

    @Test
    fun `coordinator only requests content refresh for restorable authority states`() {
        val user = AuthUser(1, "Tester", "tester@example.com")
        val granted = AccessState.Granted(BillingOverview())

        assertEquals(
            WidgetCoordinatorDecision.LOCK_AND_REFRESH,
            coordinatorDecision(SessionState.Restoring, AccessState.Loading),
        )
        assertEquals(
            WidgetCoordinatorDecision.REFRESH,
            coordinatorDecision(SessionState.Authenticated(user), granted),
        )
        assertEquals(
            WidgetCoordinatorDecision.LOCK,
            coordinatorDecision(SessionState.Authenticated(user), AccessState.Loading),
        )
        assertEquals(
            WidgetCoordinatorDecision.LOCK,
            coordinatorDecision(SessionState.Authenticated(user), AccessState.Unavailable("offline")),
        )
        assertEquals(
            WidgetCoordinatorDecision.SIGNED_OUT,
            coordinatorDecision(SessionState.SignedOut, AccessState.Loading),
        )
    }
}

private class FakeWidgetSession(
    private val events: MutableList<String>,
) : SessionRepository {
    var sessionGeneration = 0L
    override val generation: Long get() = sessionGeneration
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Restoring)
    override val state: StateFlow<SessionState> = mutableState

    override suspend fun restore(expectedGeneration: Long) {
        events += "restore"
        mutableState.value = SessionState.Authenticated(AuthUser(1, "Tester", "tester@example.com"))
    }

    override suspend fun exchangeMicrosoftToken(
        providerAccessToken: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun googleLoginChallenge() = error("Not used")

    override suspend fun exchangeGoogleCredential(
        challengeHandle: String,
        idToken: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun exchangeBrowserCode(
        code: String,
        deviceName: String,
    ): Outcome<AuthUser> = error("Not used")

    override suspend fun refresh(expectedGeneration: Long): Outcome<AuthUser> =
        Outcome.Success((mutableState.value as SessionState.Authenticated).user)

    override suspend fun replaceSession(session: AuthSession): Outcome<AuthUser> {
        mutableState.value = SessionState.Authenticated(session.user)
        return Outcome.Success(session.user)
    }

    override suspend fun logout(expectedGeneration: Long) {
        mutableState.value = SessionState.SignedOut
    }

    override fun currentAccessToken(): String? = "access-token"
}

private class FakeWidgetAccess(
    private val events: MutableList<String>,
) : AccessRepository {
    private val mutableState = MutableStateFlow<AccessState>(AccessState.Loading)
    override val state: StateFlow<AccessState> = mutableState
    var denyAccess = false

    override suspend fun refreshForSession(
        accountId: Int,
        sessionGeneration: Long,
    ): Outcome<BillingOverview> = error("Not used by this fixture")

    override suspend fun refresh(): Outcome<BillingOverview> = error("Widget must request workspace admission only")

    override suspend fun refreshWorkspaceAccess(): Outcome<Unit> {
        events += "access"
        if (denyAccess) {
            mutableState.value = AccessState.Denied("No access")
            return Outcome.Failure(AppError.Access("No access"))
        }
        mutableState.value = AccessState.Granted(null)
        return Outcome.Success(Unit)
    }

    override fun lock(reason: String) {
        mutableState.value = AccessState.Unavailable(reason)
    }

    override fun clear() {
        mutableState.value = AccessState.Loading
    }
}

private class FakeWidgetWorkspaces(
    private val events: MutableList<String>,
) : WorkspaceRepository {
    val selected = MutableStateFlow<Int?>(null)
    var selectedWorkspaceAfterRefresh: Int? = 7
    override val selectedWorkspaceId: StateFlow<Int?> = selected
    override val workspaces: Flow<List<Workspace>> = MutableStateFlow(emptyList())

    override suspend fun refresh(): Outcome<List<Workspace>> {
        events += "workspaces"
        selected.value = selectedWorkspaceAfterRefresh
        return Outcome.Success(selectedWorkspaceAfterRefresh?.let { listOf(Workspace(it, "Primary")) }.orEmpty())
    }

    override suspend fun select(workspaceId: Int): Outcome<Unit> {
        selected.value = workspaceId
        return Outcome.Success(Unit)
    }

    override suspend fun selectOwned(
        owner: CollectionOwner,
        workspaceId: Int,
    ): Outcome<Unit> = select(workspaceId)

    override suspend fun create(draft: WorkspaceDraft): Outcome<Workspace> = error("Not used")

    override suspend fun update(
        workspaceId: Int,
        draft: WorkspaceDraft,
    ): Outcome<Workspace> = error("Not used")

    override suspend fun archive(workspaceId: Int): Outcome<Unit> = error("Not used")

    override suspend fun restore(workspaceId: Int): Outcome<Workspace> = error("Not used")

    override suspend fun deletionImpact(workspaceId: Int): Outcome<WorkspaceDeletionImpact> = error("Not used")

    override suspend fun deletePermanently(
        workspaceId: Int,
        confirmation: String,
    ): Outcome<Unit> = error("Not used")

    override suspend fun startExport(workspaceId: Int): Outcome<WorkspaceExportJob> = error("Not used")

    override suspend fun exportJob(exportId: String): Outcome<WorkspaceExportJob> = error("Not used")

    override suspend fun exportDownloadLink(exportId: String): Outcome<WorkspaceExportDownloadLink> = error("Not used")

    override suspend fun cancelExport(exportId: String): Outcome<Unit> = error("Not used")
}

private class FakeWidgetAgenda(
    private val events: MutableList<String>,
) : TodayPageRepository {
    var beforeResult: () -> Unit = {}

    override val collectionOwner = MutableStateFlow<CollectionOwner?>(null)

    override suspend fun read(
        query: TodayPageQuery,
        anchors: TodayWindowAnchors,
        expectedOwner: CollectionOwner?,
        onThrottleMillis: (Long) -> Unit,
    ): Outcome<TodayPageRead> {
        assertEquals(TodayPageOrder.WIDGET, query.order)
        events += "agenda"
        beforeResult()
        return Outcome.Success(
            TodayPageRead.Paged(
                com.johnsontech.kanbantasker.core.model
                    .TodayPageSummary(emptyList(), emptyList(), emptyList(), 2, 1, "v1"),
                CollectionPage(listOf(task(1), task(2)), null, "v1", 2),
                CollectionPage(listOf(task(3)), null, "v1", 1),
            ),
        )
    }

    override suspend fun next(
        query: TodayTaskPageQuery,
        expectedOwner: CollectionOwner?,
    ): Outcome<CollectionPage<KanbanTask>> = error("Widgets never traverse further pages")

    private fun task(id: Int) = KanbanTask(id, boardId = 1, title = "Task $id", category = "To Do")
}

private class FakeWidgetStateWriter : WidgetStateWriter {
    var state = "none"
    var availableCounts: Pair<Int, Int>? = null
    var availablePublished = false
    var taskSummaries: List<WidgetTaskSummary> = emptyList()
    val deadline = 123_456L

    override fun signedOut() {
        state = "signed_out"
    }

    override fun unavailable() {
        state = "unavailable"
    }

    override fun available(
        dueToday: Int,
        overdue: Int,
        tasks: List<WidgetTaskSummary>,
    ): Long {
        state = "available"
        availablePublished = true
        availableCounts = dueToday to overdue
        taskSummaries = tasks
        return deadline
    }

    override fun invalidateIfExpired(): WidgetExpiration = WidgetExpiration.NotScheduled
}

private class FakeWidgetUpdater : TodayWidgetUpdater {
    var updates = 0

    override suspend fun update() {
        updates += 1
    }
}

private class FakeWidgetScheduler : TodayWidgetScheduler {
    var periodicScheduled = false
    var refreshRequested = false
    var expirationDeadline: Long? = null
    var expirationCanceled = false

    override fun schedulePeriodicRefresh() {
        periodicScheduled = true
    }

    override fun requestRefresh() {
        refreshRequested = true
    }

    override fun cancelRefreshes() {
        periodicScheduled = false
        refreshRequested = false
    }

    override fun scheduleExpiration(deadlineMillis: Long) {
        expirationDeadline = deadlineMillis
    }

    override fun cancelExpiration() {
        expirationCanceled = true
    }
}
