package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRepository
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccountDeletionOperation
import com.johnsontech.kanbantasker.core.model.AccountDeletionRecovery
import com.johnsontech.kanbantasker.core.model.AccountDeletionState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.SessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeletionRecoveryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val sessionState = MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(1, "Test", "test@example.test")))
    private val repository = mockk<AccountDeletionRepository>(relaxed = true)
    private val sessions = mockk<SessionRepository> { every { state } returns sessionState }
    private val recovery = AccountDeletionRecovery("https://api.example.test", 1, "operation", "receipt", System.currentTimeMillis(), 0)
    private val pending = AccountDeletionOperation("operation", AccountDeletionState.PENDING, false, null, 30_000, "receipt")

    @Before fun prepare() {
        Dispatchers.setMain(dispatcher)
        every { repository.recoveryUpdates } returns MutableSharedFlow()
        coEvery { repository.recovery() } returns recovery
        coEvery { repository.current() } returns Outcome.Success(pending)
        coEvery { repository.status(any()) } returns Outcome.Success(pending)
        coEvery { repository.clearCompleted(any()) } returns Outcome.Success(Unit)
    }

    @After fun finish() {
        Dispatchers.resetMain()
    }

    @Test fun `pending checks respect delay and stop after bounded poll budget`() =
        runTest(dispatcher) {
            val viewModel = DeletionRecoveryViewModel(repository, mockk<AccountRepository>(), sessions)
            runCurrent()
            assertNull(viewModel.state.value.completed)
            coVerify(exactly = 1) { repository.status(any()) }
            advanceTimeBy(29_999)
            runCurrent()
            coVerify(exactly = 1) { repository.status(any()) }
            advanceTimeBy(300_001)
            runCurrent()
            coVerify(exactly = 3) { repository.status(any()) }
            assertNull(viewModel.state.value.completed)
            assertEquals(false, viewModel.state.value.busy)
            coVerify(exactly = 0) { repository.begin(any(), any()) }
        }

    @Test fun `attention stops polling and retains recovery`() =
        runTest(dispatcher) {
            val attention = pending.copy(state = AccountDeletionState.REAUTHORIZATION_REQUIRED)
            coEvery { repository.current() } returns Outcome.Success(attention)
            val viewModel = DeletionRecoveryViewModel(repository, mockk<AccountRepository>(), sessions)
            runCurrent()
            advanceTimeBy(300_000)
            runCurrent()
            assertNotNull(viewModel.state.value.recovery)
            coVerify(exactly = 1) { repository.status(any()) }
            coVerify(exactly = 0) { repository.clearCompleted(any()) }
        }

    @Test fun `completed receipt preserves cancellation warnings before cleanup`() =
        runTest(dispatcher) {
            val completed =
                pending.copy(
                    state = AccountDeletionState.COMPLETED,
                    deleted = true,
                    warnings = listOf("Cancel in the App Store."),
                )
            coEvery { repository.current() } returns Outcome.Success(completed)
            val confirmed =
                recovery.copy(
                    statusReceipt = null,
                    completion =
                        com.johnsontech.kanbantasker.core.model.AccountDeletionResult(
                            true,
                            "Account deletion completed.",
                            completed.warnings,
                            completed.warningCodes,
                        ),
                )
            coEvery { repository.recovery() } returns confirmed
            val viewModel = DeletionRecoveryViewModel(repository, mockk<AccountRepository>(), sessions)
            runCurrent()
            assertEquals(
                completed.warnings,
                viewModel.state.value.completed
                    ?.warnings,
            )
            assertNull(viewModel.state.value.recovery)
            coVerify(exactly = 1) { repository.clearCompleted(confirmed) }
            coVerify(exactly = 0) { repository.current() }
        }

    @Test fun `signed out recovery uses receipt without authenticated discovery`() =
        runTest(dispatcher) {
            sessionState.value = SessionState.SignedOut
            coEvery { repository.status(any()) } returns Outcome.Success(pending.copy(state = AccountDeletionState.RECONCILIATION_REQUIRED))
            val viewModel = DeletionRecoveryViewModel(repository, mockk<AccountRepository>(), sessions)
            runCurrent()
            assertEquals(false, viewModel.state.value.signedIn)
            coVerify(exactly = 0) { repository.current() }
            coVerify(exactly = 1) { repository.status(recovery) }
        }
}
