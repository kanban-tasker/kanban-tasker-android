package com.johnsontech.kanbantasker.feature.account

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.FeedbackCategory
import com.johnsontech.kanbantasker.core.model.FeedbackScreenshotConfig
import com.johnsontech.kanbantasker.core.model.FeedbackUploadProgress
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.UserFeedback
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class FeedbackViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val repository = mockk<AccountRepository>(relaxed = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `does not request feedback config before authentication`() =
        runTest(dispatcher) {
            val viewModel = viewModel(FakeSessionRepository(SessionState.SignedOut))
            runCurrent()

            viewModel.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()

            coVerify(exactly = 0) { repository.feedbackConfig() }
            assertNull(viewModel.state.value.accountId)
        }

    @Test
    fun `loads server screenshot limits and caps the UI at three`() =
        runTest(dispatcher) {
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(maxImages = 8))
            val viewModel = viewModel()
            runCurrent()

            viewModel.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()

            assertEquals(3, viewModel.state.value.maxScreenshots)
            assertFalse(viewModel.state.value.loadingConfig)
        }

    @Test
    fun `screenshot submission requires consent and exposes aggregate progress`() =
        runTest(dispatcher) {
            val completed = CompletableDeferred<Outcome<UserFeedback>>()
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(maxImages = 3))
            coEvery { repository.submitFeedback(any(), any(), any()) } coAnswers {
                thirdArg<(FeedbackUploadProgress) -> Unit>().invoke(
                    FeedbackUploadProgress(50, 100, 0, 1),
                )
                completed.await()
            }
            val viewModel = viewModel()
            runCurrent()
            viewModel.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()
            viewModel.onAction(FeedbackAction.ChangeMessage("Details"))
            viewModel.onAction(FeedbackAction.AddScreenshots(listOf("content://one", "content://one")))

            assertFalse(viewModel.state.value.canSubmit)
            viewModel.onAction(FeedbackAction.Submit)
            coVerify(exactly = 0) { repository.submitFeedback(any(), any(), any()) }

            viewModel.onAction(FeedbackAction.ChangeScreenshotUploadConsent(true))
            viewModel.onAction(FeedbackAction.Submit)
            runCurrent()

            assertEquals(
                0.5f,
                viewModel.state.value.uploadProgress
                    ?.fraction,
            )
            completed.complete(Outcome.Success(feedback()))
            runCurrent()
            assertTrue(viewModel.state.value.submitted)
            coVerify(exactly = 1) {
                repository.submitFeedback(
                    match { it.clientKind == "android" && it.message == "Details" },
                    match { it.size == 1 && it.single().contentUri == "content://one" },
                    any(),
                )
            }
        }

    @Test
    fun `late feedback config from a previous account is ignored`() =
        runTest(dispatcher) {
            val completed = CompletableDeferred<Outcome<FeedbackScreenshotConfig>>()
            coEvery { repository.feedbackConfig() } coAnswers {
                withContext(NonCancellable) { completed.await() }
            }
            val session = FakeSessionRepository(authenticated(accountId = 7))
            val viewModel = viewModel(session)
            runCurrent()
            viewModel.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()

            session.authenticate(8)
            runCurrent()
            completed.complete(Outcome.Success(config(maxImages = 1)))
            runCurrent()

            assertEquals(8, viewModel.state.value.accountId)
            assertNull(viewModel.state.value.config)
            assertFalse(viewModel.state.value.loadingConfig)
        }

    @Test
    fun `canceling an active submission retains the complete draft`() =
        runTest(dispatcher) {
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(maxImages = 3))
            coEvery { repository.submitFeedback(any(), any(), any()) } coAnswers { awaitCancellation() }
            val viewModel = viewModel()
            runCurrent()
            viewModel.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()
            viewModel.onAction(FeedbackAction.ChangeCategory(FeedbackCategory.FEATURE_REQUEST))
            viewModel.onAction(FeedbackAction.ChangeMessage("Keep this draft"))
            viewModel.onAction(FeedbackAction.ChangeCanContact(false))
            viewModel.onAction(FeedbackAction.Submit)
            runCurrent()

            viewModel.onAction(FeedbackAction.CancelSubmission)
            runCurrent()

            val state = viewModel.state.value
            assertFalse(state.submitting)
            assertEquals(FeedbackCategory.FEATURE_REQUEST, state.category)
            assertEquals("Keep this draft", state.message)
            assertFalse(state.canContact)
            assertEquals("Sending canceled. Your feedback draft was kept.", state.operationMessage)
        }

    @Test
    fun `submission failure retains draft and retry stage`() =
        runTest(dispatcher) {
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(maxImages = 3))
            coEvery { repository.submitFeedback(any(), any(), any()) } returns
                Outcome.Failure(AppError.Network("Offline"))
            val viewModel = viewModel()
            runCurrent()
            viewModel.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()
            viewModel.onAction(FeedbackAction.ChangeMessage("Still here"))
            viewModel.onAction(FeedbackAction.Submit)
            runCurrent()

            assertEquals("Still here", viewModel.state.value.message)
            assertEquals(FeedbackFailureStage.SUBMISSION, viewModel.state.value.failureStage)
            val error = viewModel.state.value.error
            assertEquals("Offline", error?.message)
        }

    @Test
    fun `draft restoration is limited to the authenticated account`() =
        runTest(dispatcher) {
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(maxImages = 3))
            val savedState = SavedStateHandle()
            val firstSession = FakeSessionRepository(authenticated(accountId = 7))
            val first = viewModel(firstSession, savedState)
            runCurrent()
            first.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()
            first.onAction(FeedbackAction.ChangeMessage("Account seven draft"))
            first.onAction(FeedbackAction.ChangeCategory(FeedbackCategory.QUESTION_HELP))

            val recreated = viewModel(FakeSessionRepository(authenticated(accountId = 7)), savedState)
            runCurrent()
            assertEquals("Account seven draft", recreated.state.value.message)
            assertEquals(FeedbackCategory.QUESTION_HELP, recreated.state.value.category)

            val otherAccount = viewModel(FakeSessionRepository(authenticated(accountId = 8)), savedState)
            runCurrent()
            assertEquals("", otherAccount.state.value.message)
            assertEquals(8, otherAccount.state.value.accountId)
        }

    @Test
    fun `account change suppresses late upload progress and clears old account presentation`() =
        runTest(dispatcher) {
            var progressCallback: ((FeedbackUploadProgress) -> Unit)? = null
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(maxImages = 3))
            coEvery { repository.submitFeedback(any(), any(), any()) } coAnswers {
                progressCallback = thirdArg()
                awaitCancellation()
            }
            val session = FakeSessionRepository(authenticated(accountId = 7))
            val viewModel = viewModel(session)
            runCurrent()
            viewModel.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()
            viewModel.onAction(FeedbackAction.ChangeMessage("Old account"))
            viewModel.onAction(FeedbackAction.Submit)
            runCurrent()

            session.authenticate(8)
            runCurrent()
            progressCallback?.invoke(FeedbackUploadProgress(90, 100, 0, 1))

            assertEquals(8, viewModel.state.value.accountId)
            assertEquals("", viewModel.state.value.message)
            assertNull(viewModel.state.value.uploadProgress)
            assertFalse(viewModel.state.value.submitting)
        }

    @Test
    fun `confirmed submission resets once only after success is handled`() =
        runTest(dispatcher) {
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(maxImages = 3))
            coEvery { repository.submitFeedback(any(), any(), any()) } returns Outcome.Success(feedback())
            val savedState = SavedStateHandle()
            val viewModel = viewModel(savedState = savedState)
            runCurrent()
            viewModel.onAction(FeedbackAction.Open("1.2.3"))
            runCurrent()
            viewModel.onAction(FeedbackAction.ChangeMessage("Keep until confirmed"))
            viewModel.onAction(FeedbackAction.Submit)
            runCurrent()

            assertEquals("Keep until confirmed", viewModel.state.value.message)
            assertTrue(viewModel.state.value.submitted)
            viewModel.onAction(FeedbackAction.SubmittedHandled)
            viewModel.onAction(FeedbackAction.SubmittedHandled)

            assertEquals("", viewModel.state.value.message)
            assertEquals(FeedbackCategory.BUG, viewModel.state.value.category)
            val recreated = viewModel(savedState = savedState)
            runCurrent()
            assertEquals("", recreated.state.value.message)
            assertFalse(recreated.state.value.submitted)
        }

    @Test
    fun `feedback labels retain the existing wire values`() {
        assertEquals(
            listOf("Bug", "Feature Request", "Billing / Account", "Question / Help", "Other"),
            FeedbackCategory.entries.map { it.label(commerceVisible = true) },
        )
        assertEquals(
            listOf("Bug", "Feature Request", "Account", "Question / Help", "Other"),
            FeedbackCategory.entries.map { it.label(commerceVisible = false) },
        )
        assertEquals(
            listOf("bug", "feature_request", "billing_account", "question_help", "other"),
            FeedbackCategory.entries.map(FeedbackCategory::wireValue),
        )
    }

    @Test
    fun `response report stays editable across recreation and sends only after submit`() =
        runTest(dispatcher) {
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(3))
            coEvery { repository.submitFeedback(any(), any(), any()) } returns Outcome.Success(feedback())
            val report =
                com.johnsontech.kanbantasker.core.model
                    .KoraResponseReport(7, 9, 12, 13, "Harmless test response")
            val savedState = SavedStateHandle()
            val first = viewModel(savedState = savedState)
            runCurrent()
            first.onAction(FeedbackAction.Open("1.2.3", report))
            runCurrent()
            assertTrue(
                first.state.value.message
                    .contains("Harmless test response"),
            )
            coVerify(exactly = 0) { repository.submitFeedback(any(), any(), any()) }
            first.onAction(FeedbackAction.ChangeMessage("Reviewed report without private text"))
            val recreated = viewModel(savedState = savedState)
            runCurrent()
            recreated.onAction(FeedbackAction.Open("1.2.3", report))
            runCurrent()
            assertEquals("Reviewed report without private text", recreated.state.value.message)
            recreated.onAction(FeedbackAction.Submit)
            runCurrent()
            coVerify(exactly = 1) {
                repository.submitFeedback(
                    match { it.message == "Reviewed report without private text" && it.pageOrView == "android-kora-response-report" },
                    any(),
                    any(),
                )
            }
            assertTrue(recreated.state.value.submitted)
        }

    @Test
    fun `response report from another account never seeds feedback`() =
        runTest(dispatcher) {
            coEvery { repository.feedbackConfig() } returns Outcome.Success(config(3))
            val report =
                com.johnsontech.kanbantasker.core.model
                    .KoraResponseReport(8, 9, 12, 13, "Private response")
            val viewModel = viewModel()
            runCurrent()
            viewModel.onAction(FeedbackAction.Open("1.2.3", report))
            runCurrent()
            assertEquals("", viewModel.state.value.message)
            assertNull(viewModel.state.value.responseReportKey)
        }

    private fun viewModel(
        session: FakeSessionRepository = FakeSessionRepository(authenticated()),
        savedState: SavedStateHandle = SavedStateHandle(),
    ) = FeedbackViewModel(session, repository, savedState)

    private fun config(maxImages: Int) =
        FeedbackScreenshotConfig(
            enabled = true,
            available = true,
            maxImages = maxImages,
            maxImageSizeBytes = 5 * 1024 * 1024,
            maxTotalSizeBytes = 15 * 1024 * 1024,
            acceptedContentTypes = listOf("image/png", "image/jpeg"),
        )

    private fun feedback() = UserFeedback(1, "bug", "Details", "new", "completed", InstantValue(Instant.EPOCH))
}

private class FakeSessionRepository(
    initial: SessionState,
) : SessionRepository {
    private val mutableState = MutableStateFlow(initial)
    override val state: StateFlow<SessionState> = mutableState
    private var currentGeneration = if (initial is SessionState.Authenticated) 1L else 0L
    override val generation: Long get() = currentGeneration

    fun authenticate(accountId: Int) {
        val currentId = (mutableState.value as? SessionState.Authenticated)?.user?.id
        if (currentId != accountId) currentGeneration += 1
        mutableState.value = authenticated(accountId)
    }

    override suspend fun restore(expectedGeneration: Long) = Unit

    override suspend fun exchangeMicrosoftToken(
        providerAccessToken: String,
        deviceName: String,
    ): Outcome<AuthUser> = Outcome.Failure(AppError.Unexpected("Not used"))

    override suspend fun googleLoginChallenge() = Outcome.Failure(AppError.Unexpected("Not used"))

    override suspend fun exchangeGoogleCredential(
        challengeHandle: String,
        idToken: String,
        deviceName: String,
    ): Outcome<AuthUser> = Outcome.Failure(AppError.Unexpected("Not used"))

    override suspend fun exchangeBrowserCode(
        code: String,
        deviceName: String,
    ): Outcome<AuthUser> = Outcome.Failure(AppError.Unexpected("Not used"))

    override suspend fun refresh(expectedGeneration: Long): Outcome<AuthUser> = Outcome.Failure(AppError.Unexpected("Not used"))

    override suspend fun replaceSession(session: AuthSession): Outcome<AuthUser> = Outcome.Failure(AppError.Unexpected("Not used"))

    override suspend fun logout(expectedGeneration: Long) {
        currentGeneration += 1
        mutableState.value = SessionState.SignedOut
    }

    override fun currentAccessToken(): String? = null
}

private fun authenticated(accountId: Int = 7): SessionState.Authenticated =
    SessionState.Authenticated(
        AuthUser(
            id = accountId,
            displayName = "Tester $accountId",
            email = "tester$accountId@example.com",
        ),
    )
