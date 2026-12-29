package com.johnsontech.kanbantasker.ui

import androidx.lifecycle.viewModelScope
import com.johnsontech.kanbantasker.core.auth.GoogleSignInClient
import com.johnsontech.kanbantasker.core.auth.MicrosoftSignInClient
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.BoardRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.KanbanTask
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.notifications.PushRegistrationCoordinator
import com.johnsontech.kanbantasker.session.SignOutCoordinator
import com.johnsontech.kanbantasker.session.WorkspaceBootstrapper
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AppSignOutTest {
    private val account = AuthUser(7, "User", "user@example.test")
    private val session = MutableStateFlow<SessionState>(SessionState.Authenticated(account))
    private val sessions =
        mockk<SessionRepository>(relaxed = true) {
            every { state } returns session
            every { retiringGeneration } returns null
            every { beginSignOut(any()) } returns true
            every { generation } answers { (session.value as? SessionState.Authenticated)?.generation ?: 0L }
        }
    private val push = mockk<PushRegistrationCoordinator>(relaxed = true)
    private val microsoft = mockk<MicrosoftSignInClient>(relaxed = true)
    private val google = mockk<GoogleSignInClient>(relaxed = true)
    private val billing = BillingOverview()
    private val accessState = MutableStateFlow<AccessState>(AccessState.Granted(billing))
    private val access =
        mockk<AccessRepository>(relaxed = true) {
            every { state } returns accessState
            coEvery { refreshWorkspaceAccess() } returns Outcome.Success(Unit)
        }
    private val workspaces = mockk<WorkspaceRepository> { coEvery { select(any()) } returns Outcome.Success(Unit) }
    private val boards =
        mockk<BoardRepository> {
            coEvery { task(22, 33) } returns Outcome.Success(KanbanTask(33, 44, "Task", category = "Open"))
        }
    private val bootstrap = mockk<WorkspaceBootstrapper> { coEvery { prepare(any()) } returns Outcome.Success(Unit) }
    private lateinit var viewModel: AppViewModel

    @Before fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
        viewModel = newViewModel()
    }

    private fun newViewModel(): AppViewModel {
        val coordinator = SignOutCoordinator(sessions, push, microsoft, google)
        return AppViewModel(sessions, access, workspaces, bootstrap, boards, coordinator)
    }

    @After fun tearDown() {
        viewModel.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun `lost access during workspace preparation never publishes ready`() {
        // Install the interleaving before runTest drains the initial session collector.
        coEvery { bootstrap.prepare(any()) } coAnswers {
            accessState.value = AccessState.Denied("Revoked")
            Outcome.Success(Unit)
        }
        runTest {
            runCurrent()
            assertEquals(AppUiState.Locked(account, "Revoked", retryable = true), viewModel.state.value)
            coVerify(exactly = 1) { access.refreshWorkspaceAccess() }
            coVerify(exactly = 0) { access.refresh() }
        }
    }

    @Test fun `sign out hides content immediately and survives provider failures and timeout`() =
        runTest {
            coEvery { google.clearCredentialState() } throws IOException("unavailable")
            coEvery { push.unregisterBeforeLogout(0L) } throws IOException("offline")
            coEvery { microsoft.signOut() } coAnswers { awaitCancellation() }
            coEvery { sessions.logout(any()) } coAnswers { session.value = SessionState.SignedOut }
            runCurrent()
            assertTrue(viewModel.state.value is AppUiState.Ready)
            viewModel.logout()
            assertEquals(AppUiState.SigningOut, viewModel.state.value)
            viewModel.logout()
            viewModel.retry()
            runCurrent()
            assertEquals(AppUiState.SigningOut, viewModel.state.value)
            advanceUntilIdle()
            assertEquals(AppUiState.SignedOut, viewModel.state.value)
            coVerify(exactly = 1) { push.unregisterBeforeLogout(0L) }
            coVerify(exactly = 1) { sessions.logout(0L) }
        }

    @Test fun `an activity starting during provider cleanup cannot show the outgoing account`() =
        runTest {
            viewModel.viewModelScope.cancel()
            clearMocks(access, bootstrap, answers = false)
            every { sessions.retiringGeneration } returns 0L
            viewModel = newViewModel()
            advanceUntilIdle()
            assertEquals(AppUiState.Restoring, viewModel.state.value)
            coVerify(exactly = 0) { access.refresh() }
            coVerify(exactly = 0) { access.refreshWorkspaceAccess() }
            coVerify(exactly = 0) { bootstrap.prepare(any()) }
            session.value = SessionState.SignedOut
            advanceUntilIdle()
            assertEquals(AppUiState.SignedOut, viewModel.state.value)
        }

    @Test fun `a session retiring in another activity cannot open a notification`() =
        runTest {
            runCurrent()
            every { sessions.retiringGeneration } returns 0L
            assertFalse(viewModel.requestTaskDeepLink(22, 33, reminderAccount = account.id))
            advanceUntilIdle()
            coVerify(exactly = 0) { workspaces.select(any()) }
            coVerify(exactly = 0) { boards.task(any(), any()) }
        }

    @Test fun `a cold reminder cannot navigate a different restored account`() =
        runTest {
            session.value = SessionState.Restoring
            runCurrent()
            assertTrue(viewModel.requestTaskDeepLink(22, 33, reminderAccount = 8))
            session.value = SessionState.Authenticated(account, 1L)
            advanceUntilIdle()
            assertFalse(viewModel.requestTaskDeepLink(22, 33, reminderAccount = 8))
            coVerify(exactly = 0) { workspaces.select(any()) }
            coVerify(exactly = 0) { boards.task(any(), any()) }
        }

    @Test fun `terminal signed out drops cold reminder even if the same user logs in later`() =
        runTest {
            session.value = SessionState.Restoring
            runCurrent()
            assertTrue(viewModel.requestTaskDeepLink(22, 33, reminderAccount = account.id))
            session.value = SessionState.SignedOut
            runCurrent()
            assertFalse(viewModel.requestTaskDeepLink(22, 33, reminderAccount = account.id))
            session.value = SessionState.Authenticated(account, 1L)
            advanceUntilIdle()
            coVerify(exactly = 0) { workspaces.select(any()) }
            coVerify(exactly = 0) { boards.task(any(), any()) }
        }

    @Test fun `a cold reminder opens for its restored owner after access validation`() =
        runTest {
            session.value = SessionState.Restoring
            runCurrent()
            assertTrue(viewModel.requestTaskDeepLink(22, 33, reminderAccount = account.id))
            coVerify(exactly = 0) { boards.task(any(), any()) }
            session.value = SessionState.Authenticated(account, 1L)
            advanceUntilIdle()
            coVerify(exactly = 1) { boards.task(22, 33) }
        }

    @Test fun `a reminder tapped offline or during sign out cannot navigate the next account`() =
        runTest {
            coEvery { sessions.logout(any()) } coAnswers { session.value = SessionState.SignedOut }
            runCurrent()
            accessState.value = AccessState.Unavailable("Offline")
            runCurrent()
            assertTrue(viewModel.state.value is AppUiState.Locked)
            assertTrue(viewModel.requestTaskDeepLink(22, 33))
            viewModel.logout()
            assertFalse(viewModel.requestTaskDeepLink(22, 33))
            advanceUntilIdle()
            assertEquals(AppUiState.SignedOut, viewModel.state.value)
            val other = AuthUser(8, "Other", "other@example.test")
            accessState.value = AccessState.Granted(billing)
            session.value = SessionState.Authenticated(other, 1L)
            advanceUntilIdle()
            assertEquals(other, (viewModel.state.value as? AppUiState.Ready)?.user)
            coVerify(exactly = 0) { workspaces.select(any()) }
            coVerify(exactly = 0) { boards.task(any(), any()) }
            assertNull(viewModel.taskDeepLink.value)
            assertNull(viewModel.takeTaskForRecovery())
        }

    @Test fun `a reminder tapped offline resolves only once in the new activity after fresh validation`() =
        runTest {
            runCurrent()
            accessState.value = AccessState.Unavailable("Offline")
            runCurrent()
            assertTrue(viewModel.requestTaskDeepLink(22, 33))
            coVerify(exactly = 0) { workspaces.select(any()) }
            accessState.value = AccessState.Granted(billing)
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(AppUiState.Ready(account, recreateFeatures = true), viewModel.state.value)
            coVerify(exactly = 0) { workspaces.select(any()) }
            val recovery = TaskLinkRecovery()
            val id = recovery.offer(requireNotNull(viewModel.takeTaskForRecovery()))
            assertNull(viewModel.takeTaskForRecovery())
            viewModel.viewModelScope.cancel()
            viewModel = newViewModel()
            val target = requireNotNull(recovery.take(id))
            assertNull(recovery.take(id))
            assertTrue(viewModel.requestTaskDeepLink(target.workspaceId, target.taskId, target.owner))
            coVerify(exactly = 0) { workspaces.select(any()) }
            advanceUntilIdle()
            assertEquals(33, viewModel.taskDeepLink.value?.taskId)
            coVerify(exactly = 1) { workspaces.select(22) }
            coVerify(exactly = 1) { boards.task(22, 33) }
        }

    @Test fun `a recovered link cannot transfer across account or generation changes`() =
        runTest {
            val owner = TaskLinkRecovery.Owner(account.id, 0L)
            assertFalse(viewModel.requestTaskDeepLink(22, 33, owner.copy(accountId = 8)))
            assertFalse(viewModel.requestTaskDeepLink(22, 33, owner.copy(generation = 1L)))
            assertTrue(viewModel.requestTaskDeepLink(22, 33, owner))
            session.value = SessionState.Authenticated(account, 1L)
            advanceUntilIdle()
            assertEquals(AppUiState.Ready(account), viewModel.state.value)
            coVerify(exactly = 0) { workspaces.select(any()) }
            coVerify(exactly = 0) { boards.task(any(), any()) }
            assertNull(viewModel.taskDeepLink.value)
        }

    @Test fun `a replacement during selection prevents the old links fallback refresh`() =
        runTest {
            runCurrent()
            coEvery { workspaces.select(22) } coAnswers {
                session.value = SessionState.Authenticated(AuthUser(8, "Other", "other@example.test"), 1L)
                Outcome.Failure(AppError.Validation("Uncached workspace"))
            }
            assertTrue(viewModel.requestTaskDeepLink(22, 33))
            advanceUntilIdle()
            coVerify(exactly = 1) { workspaces.select(22) }
            coVerify(exactly = 0) { workspaces.refresh() }
            coVerify(exactly = 0) { boards.task(any(), any()) }
        }

    @Test fun `a session replacement after selection prevents the old task lookup`() =
        runTest {
            runCurrent()
            coEvery { workspaces.select(22) } coAnswers {
                session.value = SessionState.Authenticated(account, 1L)
                Outcome.Success(Unit)
            }
            assertTrue(viewModel.requestTaskDeepLink(22, 33))
            advanceUntilIdle()
            coVerify(exactly = 1) { workspaces.select(22) }
            coVerify(exactly = 0) { boards.task(any(), any()) }
        }

    @Test fun `a retiring session cannot send or receive a recovery link`() =
        runTest {
            runCurrent()
            accessState.value = AccessState.Unavailable("Offline")
            runCurrent()
            assertTrue(viewModel.requestTaskDeepLink(22, 33))
            accessState.value = AccessState.Granted(billing)
            viewModel.retry()
            advanceUntilIdle()
            assertTrue(viewModel.requestTaskDeepLink(22, 99))
            advanceUntilIdle()
            every { sessions.generation } returns 1L
            assertNull(viewModel.takeTaskForRecovery())
            assertFalse(viewModel.requestTaskDeepLink(22, 33, TaskLinkRecovery.Owner(account.id, 0L)))
            coVerify(exactly = 0) { workspaces.select(any()) }
        }

    @Test fun `a superseded or unknown recovery id cannot take the latest task`() {
        val recovery = TaskLinkRecovery()
        val task = TaskLinkRecovery.Target(22, 33, TaskLinkRecovery.Owner(account.id, 0L))
        val first = recovery.offer(task)
        val latest = recovery.offer(task.copy(taskId = 34))
        assertNull(recovery.take(first))
        assertNull(recovery.take("external"))
        assertEquals(34, recovery.take(latest)?.taskId)
        assertNull(recovery.take(latest))
        val discarded = recovery.offer(task)
        recovery.clear()
        assertNull(recovery.take(discarded))
    }

    @Test fun `incomplete cleanup only offers sign out and repeated failures permit retry`() =
        runTest {
            val pending = SessionState.Locked(null, "Cleanup failed", signOutPending = true)
            coEvery { sessions.logout(any()) } coAnswers { session.value = pending }
            runCurrent()
            repeat(2) {
                viewModel.logout()
                advanceUntilIdle()
                assertEquals(AppUiState.Locked(null, pending.reason, retryable = false), viewModel.state.value)
                assertFalse(viewModel.requestTaskDeepLink(22, 33))
            }
            coEvery { sessions.logout(any()) } coAnswers { session.value = SessionState.SignedOut }
            viewModel.retry()
            advanceUntilIdle()
            assertEquals(AppUiState.SignedOut, viewModel.state.value)
            coVerify(exactly = 0) { sessions.refresh(any()) }
        }

    @Test fun `replacement during device cleanup is not signed out`() =
        runTest {
            val replacement = AuthUser(8, "Other", "other@example.test")
            coEvery { push.unregisterBeforeLogout(0L) } coAnswers { session.value = SessionState.Authenticated(replacement, 1L) }
            runCurrent()
            viewModel.logout()
            advanceUntilIdle()
            assertEquals(AppUiState.Ready(replacement), viewModel.state.value)
            coVerify(exactly = 0) { sessions.logout(any()) }
        }

    @Test fun `replacement session for the same user also survives late cleanup`() =
        runTest {
            coEvery { google.clearCredentialState() } coAnswers { session.value = SessionState.Authenticated(account, 1L) }
            runCurrent()
            viewModel.logout()
            advanceUntilIdle()
            assertEquals(AppUiState.Ready(account), viewModel.state.value)
            coVerify(exactly = 0) { sessions.logout(any()) }
        }
}
