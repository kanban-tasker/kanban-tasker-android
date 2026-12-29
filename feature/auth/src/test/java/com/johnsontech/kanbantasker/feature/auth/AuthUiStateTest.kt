package com.johnsontech.kanbantasker.feature.auth

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.SessionState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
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

@OptIn(ExperimentalCoroutinesApi::class)
class AuthUiStateTest {
    @Before
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `rejected browser return during restoration leaves no warning for a later sign out`() =
        runTest {
            val session = MutableStateFlow<SessionState>(SessionState.Restoring)
            val repository = mockk<SessionRepository>()
            every { repository.state } returns session
            coEvery { repository.exchangeBrowserCode(any(), any()) } coAnswers {
                session.value = SessionState.Authenticated(AuthUser(7, "Ada", "ada@example.test"))
                Outcome.Failure(AppError.Authentication("Account changed"))
            }
            val viewModel = AuthViewModel(repository)
            viewModel.exchangeBrowserCode("return", "device")
            runCurrent()
            session.value = SessionState.SignedOut
            assertEquals(AuthUiState(), viewModel.state.value)
        }

    @Test
    fun `a failed browser login still shows the failure when signed out`() =
        runTest {
            val repository = mockk<SessionRepository>()
            every { repository.state } returns MutableStateFlow(SessionState.SignedOut)
            coEvery { repository.exchangeBrowserCode(any(), any()) } returns
                Outcome.Failure(AppError.Authentication("Sign in again"))
            val viewModel = AuthViewModel(repository)
            viewModel.exchangeBrowserCode("expired", "device")
            runCurrent()
            assertEquals(AuthUiState(error = "Sign in again"), viewModel.state.value)
        }

    @Test
    fun `browser failure waits for restore and stays hidden after authenticated then signed out`() =
        runTest {
            val session = MutableStateFlow<SessionState>(SessionState.Restoring)
            val repository = mockk<SessionRepository>()
            every { repository.state } returns session
            val viewModel = AuthViewModel(repository)
            viewModel.browserSignInFailed("Missing code")
            runCurrent()
            assertNull(viewModel.state.value.error)
            session.value = SessionState.Authenticated(AuthUser(7, "Ada", "ada@example.test"))
            runCurrent()
            session.value = SessionState.SignedOut
            runCurrent()
            assertEquals(AuthUiState(), viewModel.state.value)
        }

    @Test
    fun `browser failure during empty restore still reaches the sign in screen`() =
        runTest {
            val session = MutableStateFlow<SessionState>(SessionState.Restoring)
            val repository = mockk<SessionRepository>()
            every { repository.state } returns session
            val viewModel = AuthViewModel(repository)
            viewModel.browserSignInFailed("Missing code")
            runCurrent()
            session.value = SessionState.SignedOut
            runCurrent()
            assertEquals(AuthUiState(error = "Missing code"), viewModel.state.value)
        }

    @Test
    fun `default state is idle without an error`() {
        val state = AuthUiState()

        assertFalse(state.loading)
        assertNull(state.error)
        assertNull(state.notice)
    }

    @Test
    fun `provider progress cancellation and failure are observable`() {
        val viewModel = AuthViewModel(mockk<SessionRepository>(relaxed = true))

        viewModel.providerSignInStarted()
        assertTrue(viewModel.state.value.loading)

        viewModel.providerSignInCanceled()
        assertEquals(AuthUiState(), viewModel.state.value)

        viewModel.providerSignInFailed("Sign-in failed")
        assertEquals(AuthUiState(error = "Sign-in failed"), viewModel.state.value)

        viewModel.accountDeleted("Account deleted with follow-up guidance.")
        assertEquals(
            AuthUiState(notice = "Account deleted with follow-up guidance."),
            viewModel.state.value,
        )
    }
}
