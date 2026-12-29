package com.johnsontech.kanbantasker.feature.account

import androidx.lifecycle.SavedStateHandle
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountDeletionRepository
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.NotificationsRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.domain.WorkspaceRepository
import com.johnsontech.kanbantasker.core.model.AccountDeletionResult
import com.johnsontech.kanbantasker.core.model.AccountDeletionStart
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.IdentityLinkResult
import com.johnsontech.kanbantasker.core.model.NotificationPreferences
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.model.UserIdentity
import io.mockk.coEvery
import io.mockk.coVerify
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountLifecycleViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val sessionState = MutableStateFlow<SessionState>(SessionState.SignedOut)
    private val workspaceItems = MutableStateFlow(emptyList<com.johnsontech.kanbantasker.core.model.Workspace>())
    private val selectedWorkspaceId = MutableStateFlow<Int?>(null)
    private var accountGeneration = 1L
    private val session =
        mockk<SessionRepository>(relaxed = true) {
            every { state } returns sessionState
            every { this@mockk.generation } answers { accountGeneration }
        }
    private val account = mockk<AccountRepository>(relaxed = true)
    private val deletion = mockk<AccountDeletionRepository>(relaxed = true)
    private val billing = mockk<BillingRepository>(relaxed = true)
    private val notifications = mockk<NotificationsRepository>(relaxed = true)
    private val workspaces =
        mockk<WorkspaceRepository>(relaxed = true) {
            every { this@mockk.workspaces } returns workspaceItems
            every { selectedWorkspaceId } returns this@AccountLifecycleViewModelTest.selectedWorkspaceId
        }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        coEvery { billing.refresh() } returns Outcome.Success(BillingOverview())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `More makes no authenticated request before a session exists`() =
        runTest(dispatcher) {
            MoreViewModel(session, account, workspaces)
            runCurrent()

            coVerify(exactly = 0) { account.currentUser() }
            coVerify(exactly = 0) { account.announcements() }
        }

    @Test
    fun `More keeps the session presentation when an authoritative refresh fails`() =
        runTest(dispatcher) {
            val fallback = user(7)
            coEvery { account.currentUser() } returns Outcome.Failure(AppError.Network("Offline"))
            coEvery { account.announcements() } returns Outcome.Failure(AppError.Network("Offline"))
            val viewModel = MoreViewModel(session, account, workspaces)

            sessionState.value = SessionState.Authenticated(fallback)
            runCurrent()

            assertEquals(fallback, viewModel.state.value.user)
            assertNotNull(viewModel.state.value.error)
        }

    @Test
    fun `settings makes no authenticated request before a session exists`() =
        runTest(dispatcher) {
            val coordinator = AccountFlowCoordinator(account, session)
            AccountSettingsViewModel(session, account, billing, notifications, workspaces, coordinator, SavedStateHandle())
            runCurrent()

            coVerify(exactly = 0) { account.currentUser() }
            coVerify(exactly = 0) { account.identities() }
            coVerify(exactly = 0) { notifications.preferences() }
        }

    @Test
    fun `explicit account refresh also refreshes authoritative billing access`() =
        runTest(dispatcher) {
            val authenticated = user(13)
            sessionState.value = SessionState.Authenticated(authenticated)
            coEvery { account.currentUser() } returns Outcome.Success(authenticated)
            coEvery { account.identities() } returns Outcome.Success(emptyList())
            coEvery { notifications.preferences() } returns Outcome.Success(NotificationPreferences())
            val viewModel =
                AccountSettingsViewModel(
                    session,
                    account,
                    billing,
                    notifications,
                    workspaces,
                    AccountFlowCoordinator(account, session),
                    SavedStateHandle(),
                )
            runCurrent()
            coVerify(exactly = 0) { billing.refresh() }

            viewModel.refresh()
            runCurrent()

            coVerify(exactly = 1) { billing.refresh() }
            assertEquals(
                "Account and access refreshed.",
                (viewModel.state.value.operationFeedback as AccountOperationFeedback.Success).message,
            )
        }

    @Test
    fun `billing refresh failure keeps refreshed account details and offers retry`() =
        runTest(dispatcher) {
            val authenticated = user(14)
            val refreshed = authenticated.copy(displayName = "Refreshed Android User")
            sessionState.value = SessionState.Authenticated(authenticated)
            coEvery { account.currentUser() } returnsMany
                listOf(Outcome.Success(authenticated), Outcome.Success(refreshed))
            coEvery { account.identities() } returns Outcome.Success(emptyList())
            coEvery { notifications.preferences() } returns Outcome.Success(NotificationPreferences())
            coEvery { billing.refresh() } returns Outcome.Failure(AppError.Network("Billing offline"))
            val viewModel =
                AccountSettingsViewModel(
                    session,
                    account,
                    billing,
                    notifications,
                    workspaces,
                    AccountFlowCoordinator(account, session),
                    SavedStateHandle(),
                )
            runCurrent()

            viewModel.refresh()
            runCurrent()

            assertEquals(
                "Refreshed Android User",
                viewModel.state.value.user
                    ?.displayName,
            )
            assertTrue(viewModel.state.value.operationFeedback is AccountOperationFeedback.PartialFailure)
            assertEquals(AccountSettingsRetryAction.RefreshAccount, viewModel.state.value.retryAction)
        }

    @Test
    fun `pending provider result is consumed when settings route is created`() =
        runTest(dispatcher) {
            val authenticated = user(11)
            sessionState.value = SessionState.Authenticated(authenticated)
            coEvery { account.currentUser() } returns Outcome.Success(authenticated)
            coEvery { account.identities() } returns Outcome.Success(emptyList())
            coEvery { notifications.preferences() } returns Outcome.Success(NotificationPreferences())
            val coordinator = AccountFlowCoordinator(account, session)
            coordinator.reportIdentityLinked(AccountIdentityProvider.APPLE)

            val viewModel =
                AccountSettingsViewModel(
                    session,
                    account,
                    billing,
                    notifications,
                    workspaces,
                    coordinator,
                    SavedStateHandle(),
                )
            runCurrent()

            assertEquals(null, coordinator.result.value)
            assertEquals(
                "Apple sign-in method linked.",
                (viewModel.state.value.operationFeedback as AccountOperationFeedback.Success).message,
            )
        }

    @Test
    fun `pending already-linked result remains distinct when settings route is created`() =
        runTest(dispatcher) {
            val authenticated = user(12)
            sessionState.value = SessionState.Authenticated(authenticated)
            coEvery { account.currentUser() } returns Outcome.Success(authenticated)
            coEvery { account.identities() } returns Outcome.Success(emptyList())
            coEvery { notifications.preferences() } returns Outcome.Success(NotificationPreferences())
            val coordinator = AccountFlowCoordinator(account, session)
            coordinator.reportIdentityLinked(
                provider = AccountIdentityProvider.APPLE,
                result = IdentityLinkResult.ALREADY_LINKED,
            )

            val viewModel =
                AccountSettingsViewModel(
                    session,
                    account,
                    billing,
                    notifications,
                    workspaces,
                    coordinator,
                    SavedStateHandle(),
                )
            runCurrent()

            assertEquals(null, coordinator.result.value)
            assertEquals(
                "Apple sign-in is already linked.",
                (viewModel.state.value.operationFeedback as AccountOperationFeedback.Success).message,
            )
        }

    @Test
    fun `delete account waits for explicit route load`() =
        runTest(dispatcher) {
            sessionState.value = SessionState.Authenticated(user(4))
            DeleteAccountViewModel(
                session,
                account,
                AccountFlowCoordinator(account, session),
                SavedStateHandle(),
                deletion,
            )
            runCurrent()

            coVerify(exactly = 0) { account.currentUser() }
            coVerify(exactly = 0) { account.deletionSummary() }
        }

    @Test
    fun `settings restores a billing contact draft only for the same account`() =
        runTest(dispatcher) {
            val authenticated = user(7).copy(billingEmail = "saved@example.test")
            sessionState.value = SessionState.Authenticated(authenticated)
            coEvery { account.currentUser() } returns Outcome.Success(authenticated)
            coEvery { account.identities() } returns Outcome.Success(emptyList())
            coEvery { notifications.preferences() } returns Outcome.Success(NotificationPreferences())
            val savedState =
                SavedStateHandle(
                    mapOf(
                        "account-settings.account-id" to authenticated.id,
                        "account-settings.billing-email" to "draft@example.test",
                    ),
                )

            val viewModel =
                AccountSettingsViewModel(
                    session,
                    account,
                    billing,
                    notifications,
                    workspaces,
                    AccountFlowCoordinator(account, session),
                    savedState,
                )
            runCurrent()

            assertEquals("draft@example.test", viewModel.state.value.billingEmailDraft)
            assertTrue(viewModel.state.value.billingEmailDirty)
        }

    @Test
    fun `settings discards a saved draft owned by another account`() =
        runTest(dispatcher) {
            val authenticated = user(8).copy(billingEmail = "current@example.test")
            sessionState.value = SessionState.Authenticated(authenticated)
            coEvery { account.currentUser() } returns Outcome.Success(authenticated)
            coEvery { account.identities() } returns Outcome.Success(emptyList())
            coEvery { notifications.preferences() } returns Outcome.Success(NotificationPreferences())
            val savedState =
                SavedStateHandle(
                    mapOf(
                        "account-settings.account-id" to 7,
                        "account-settings.billing-email" to "other@example.test",
                    ),
                )

            val viewModel =
                AccountSettingsViewModel(
                    session,
                    account,
                    billing,
                    notifications,
                    workspaces,
                    AccountFlowCoordinator(account, session),
                    savedState,
                )
            runCurrent()

            assertEquals("current@example.test", viewModel.state.value.billingEmailDraft)
            assertEquals(false, viewModel.state.value.billingEmailDirty)
        }

    @Test
    fun `settings retries the billing contact mutation that failed`() =
        runTest(dispatcher) {
            val identities = listOf(verifiedIdentity(id = 3, email = "new@example.test"))
            val authenticated = user(9).copy(billingEmail = "saved@example.test", identities = identities)
            val updated = authenticated.copy(billingEmail = "new@example.test")
            sessionState.value = SessionState.Authenticated(authenticated)
            coEvery { account.currentUser() } returns Outcome.Success(authenticated)
            coEvery { account.identities() } returns Outcome.Success(identities)
            coEvery { notifications.preferences() } returns Outcome.Success(NotificationPreferences())
            coEvery { account.updateBillingContact("new@example.test") } returnsMany
                listOf(
                    Outcome.Failure(AppError.Network("Offline")),
                    Outcome.Success(updated),
                )
            val viewModel =
                AccountSettingsViewModel(
                    session,
                    account,
                    billing,
                    notifications,
                    workspaces,
                    AccountFlowCoordinator(account, session),
                    SavedStateHandle(),
                )
            runCurrent()
            viewModel.updateBillingEmail("new@example.test")

            viewModel.saveBillingContact()
            runCurrent()
            assertEquals(AccountSettingsRetryAction.SaveBillingContact, viewModel.state.value.retryAction)
            viewModel.retryOperation()
            runCurrent()

            coVerify(exactly = 2) { account.updateBillingContact("new@example.test") }
            assertEquals(
                "new@example.test",
                viewModel.state.value.user
                    ?.billingEmail,
            )
        }

    @Test
    fun `settings accepts only deduplicated verified linked identity emails`() =
        runTest(dispatcher) {
            val identities =
                listOf(
                    verifiedIdentity(id = 1, email = "Billing@Example.test"),
                    verifiedIdentity(id = 2, email = " billing@example.test "),
                    verifiedIdentity(id = 3, email = "other@example.test", verified = false),
                    verifiedIdentity(id = 4, email = "receipts@example.test"),
                )
            val authenticated = user(10).copy(billingEmail = "legacy@example.test", identities = identities)
            sessionState.value = SessionState.Authenticated(authenticated)
            coEvery { account.currentUser() } returns Outcome.Success(authenticated)
            coEvery { account.identities() } returns Outcome.Success(identities)
            coEvery { notifications.preferences() } returns Outcome.Success(NotificationPreferences())
            val viewModel =
                AccountSettingsViewModel(
                    session,
                    account,
                    billing,
                    notifications,
                    workspaces,
                    AccountFlowCoordinator(account, session),
                    SavedStateHandle(),
                )
            runCurrent()

            assertEquals(
                listOf("Billing@Example.test", "receipts@example.test"),
                viewModel.state.value.verifiedBillingEmails,
            )
            viewModel.updateBillingEmail("other@example.test")
            assertEquals("legacy@example.test", viewModel.state.value.billingEmailDraft)
            viewModel.updateBillingEmail("billing@example.test")
            assertEquals("Billing@Example.test", viewModel.state.value.billingEmailDraft)
            assertTrue(viewModel.state.value.canSaveBillingContact)
        }

    @Test
    fun `delete retry retains the Apple grant after a transient failure`() =
        runTest(dispatcher) {
            sessionState.value = SessionState.Authenticated(user(4))
            coEvery { deletion.begin("DELETE", "apple-grant") } returnsMany
                listOf(
                    Outcome.Failure(AppError.Network("Offline")),
                    Outcome.Success(AccountDeletionStart.LegacyCompleted(AccountDeletionResult(deleted = true))),
                )
            val viewModel =
                DeleteAccountViewModel(
                    session,
                    account,
                    AccountFlowCoordinator(account, session),
                    SavedStateHandle(),
                    deletion,
                )
            runCurrent()
            viewModel.updateConfirmation("DELETE")

            viewModel.requestDelete("apple-grant")
            runCurrent()
            viewModel.retry("https://callback.example.test", "apple-grant")
            runCurrent()

            coVerify(exactly = 2) { deletion.begin("DELETE", "apple-grant") }
            assertEquals(
                true,
                viewModel.state.value.completedDeletion
                    ?.deleted,
            )
        }

    private fun user(id: Int) = AuthUser(id, "Android User", "android$id@example.test")

    private fun verifiedIdentity(
        id: Int,
        email: String,
        verified: Boolean = true,
    ) = UserIdentity(
        id = id,
        provider = "microsoft",
        issuer = "https://issuer.example.test",
        subject = "subject-$id",
        email = email,
        emailVerified = verified,
    )
}
