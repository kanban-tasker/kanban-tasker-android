package com.johnsontech.kanbantasker.feature.account

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccountRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AuthSession
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.IdentityLinkOutcome
import com.johnsontech.kanbantasker.core.model.IdentityLinkResult
import com.johnsontech.kanbantasker.core.model.InstantValue
import com.johnsontech.kanbantasker.core.model.SessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class AccountFlowCoordinatorTest {
    private val repository = mockk<AccountRepository>()
    private val sessionState =
        MutableStateFlow<SessionState>(SessionState.Authenticated(AuthUser(7, "Android User", "user@example.test")))
    private var accountGeneration = 1L
    private val session =
        mockk<SessionRepository> {
            every { state } returns sessionState
            every { this@mockk.generation } answers { this@AccountFlowCoordinatorTest.accountGeneration }
        }

    @Test
    fun `Microsoft linking is completed outside the screen and handed off as a typed result`() =
        runTest {
            coEvery { repository.linkMicrosoft("provider-token") } returns linkedOutcome()
            val coordinator = AccountFlowCoordinator(repository, session)

            coordinator.linkMicrosoft("provider-token")

            assertEquals(
                AccountFlowResult.IdentityLinked(AccountIdentityProvider.MICROSOFT, IdentityLinkResult.LINKED),
                coordinator.result.value?.result,
            )
            coVerify(exactly = 1) { repository.linkMicrosoft("provider-token") }
        }

    @Test
    fun `Microsoft already-linked result is preserved for account presentation`() =
        runTest {
            coEvery { repository.linkMicrosoft("provider-token") } returns
                linkedOutcome(IdentityLinkResult.ALREADY_LINKED)
            val coordinator = AccountFlowCoordinator(repository, session)

            coordinator.linkMicrosoft("provider-token")

            assertEquals(
                AccountFlowResult.IdentityLinked(
                    AccountIdentityProvider.MICROSOFT,
                    IdentityLinkResult.ALREADY_LINKED,
                ),
                coordinator.result.value?.result,
            )
        }

    @Test
    fun `provider tokens are rejected when missing`() =
        runTest {
            val coordinator = AccountFlowCoordinator(repository, session)

            coordinator.linkMicrosoft("")

            assertEquals(
                AccountIdentityProvider.MICROSOFT,
                (coordinator.result.value?.result as AccountFlowResult.IdentityLinkFailed).provider,
            )
            coVerify(exactly = 0) { repository.linkMicrosoft(any()) }
        }

    @Test
    fun `signed out sessions cannot start provider linking`() =
        runTest {
            sessionState.value = SessionState.SignedOut
            val coordinator = AccountFlowCoordinator(repository, session)

            coordinator.linkMicrosoft("provider-token")

            assertNull(coordinator.result.value)
            coVerify(exactly = 0) { repository.linkMicrosoft(any()) }
        }

    @Test
    fun `in flight result is discarded after the account generation changes`() =
        runTest {
            val resultGate = CompletableDeferred<Unit>()
            coEvery { repository.linkMicrosoft("provider-token") } coAnswers {
                resultGate.await()
                linkedOutcome()
            }
            val coordinator = AccountFlowCoordinator(repository, session)
            val first = launch { coordinator.linkMicrosoft("provider-token") }
            runCurrent()

            accountGeneration += 1
            sessionState.value = SessionState.Authenticated(AuthUser(8, "Other User", "other@example.test"))
            resultGate.complete(Unit)
            first.join()
            advanceUntilIdle()

            assertNull(coordinator.result.value)
        }

    @Test
    fun `Microsoft provider exchange is single flight`() =
        runTest {
            val resultGate = CompletableDeferred<Unit>()
            coEvery { repository.linkMicrosoft("provider-token") } coAnswers {
                resultGate.await()
                linkedOutcome()
            }
            val coordinator = AccountFlowCoordinator(repository, session)
            val first = launch { coordinator.linkMicrosoft("provider-token") }
            runCurrent()
            val second = launch { coordinator.linkMicrosoft("provider-token") }
            runCurrent()

            resultGate.complete(Unit)
            first.join()
            second.join()

            coVerify(exactly = 1) { repository.linkMicrosoft("provider-token") }
        }

    @Test
    fun `late unlink cannot sign a previous user back in after sign out and account switch`() =
        runTest {
            coEvery { repository.reauthorizeIdentityUnlinkWithMicrosoft(41, "provider-token") } returns
                Outcome.Success(
                    com.johnsontech.kanbantasker.core.model.IdentityReauthorizationGrant(
                        reauthorizationGrant = "opaque-grant",
                        expiresAt = InstantValue(Instant.now().plusSeconds(300)),
                    ),
                )
            coEvery { repository.unlinkIdentity(41, "opaque-grant") } coAnswers {
                accountGeneration += 1
                sessionState.value = SessionState.Authenticated(AuthUser(8, "Other User", "other@example.test"))
                Outcome.Success(replacementSession())
            }
            val coordinator = AccountFlowCoordinator(repository, session)
            coordinator.unlinkWithMicrosoft(41, "provider-token")
            coVerify(exactly = 1) { repository.unlinkIdentity(any(), any()) }
            coVerify(exactly = 0) { session.replaceSession(any()) }
            assertNull(coordinator.notice.value)
        }

    @Test
    fun `successful unlink publishes one notice for the rotated session generation`() =
        runTest {
            val replacement = replacementSession()
            coEvery { repository.reauthorizeIdentityUnlinkWithMicrosoft(41, "provider-token") } returns
                Outcome.Success(
                    com.johnsontech.kanbantasker.core.model.IdentityReauthorizationGrant(
                        reauthorizationGrant = "opaque-grant",
                        expiresAt = InstantValue(Instant.now().plusSeconds(300)),
                    ),
                )
            coEvery { repository.unlinkIdentity(41, "opaque-grant") } returns Outcome.Success(replacement)
            coEvery { session.replaceSession(replacement) } coAnswers {
                accountGeneration += 1
                sessionState.value = SessionState.Authenticated(replacement.user)
                Outcome.Success(replacement.user)
            }
            val coordinator = AccountFlowCoordinator(repository, session)

            coordinator.unlinkWithMicrosoft(41, "provider-token")

            val notice = requireNotNull(coordinator.notice.value)
            assertEquals("Sign-in method removed.", notice.message)
            assertEquals(accountGeneration, notice.sessionGeneration)
            assertEquals(7, notice.accountId)
            assertEquals(true, coordinator.isCurrent(notice))

            coordinator.consumeNotice(notice)

            assertNull(coordinator.notice.value)
        }

    @Test
    fun `notice from a prior account generation is not current`() =
        runTest {
            val replacement = replacementSession()
            coEvery { repository.reauthorizeIdentityUnlinkWithMicrosoft(41, "provider-token") } returns
                Outcome.Success(
                    com.johnsontech.kanbantasker.core.model.IdentityReauthorizationGrant(
                        reauthorizationGrant = "opaque-grant",
                        expiresAt = InstantValue(Instant.now().plusSeconds(300)),
                    ),
                )
            coEvery { repository.unlinkIdentity(41, "opaque-grant") } returns Outcome.Success(replacement)
            coEvery { session.replaceSession(replacement) } coAnswers {
                accountGeneration += 1
                sessionState.value = SessionState.Authenticated(replacement.user)
                Outcome.Success(replacement.user)
            }
            val coordinator = AccountFlowCoordinator(repository, session)
            coordinator.unlinkWithMicrosoft(41, "provider-token")
            val notice = requireNotNull(coordinator.notice.value)

            accountGeneration += 1
            sessionState.value = SessionState.Authenticated(AuthUser(8, "Other User", "other@example.test"))

            assertEquals(false, coordinator.isCurrent(notice))
        }

    private fun linkedOutcome(result: IdentityLinkResult = IdentityLinkResult.LINKED) =
        Outcome.Success(
            IdentityLinkOutcome(
                user = AuthUser(7, "Android User", "user@example.test"),
                result = result,
            ),
        )

    private fun replacementSession() =
        AuthSession(
            accessToken = "replacement-access",
            accessTokenExpiresAt = InstantValue(Instant.now().plusSeconds(3_600)),
            refreshToken = "replacement-refresh",
            refreshTokenExpiresAt = InstantValue(Instant.now().plusSeconds(86_400)),
            user = AuthUser(7, "Android User", "user@example.test", currentIdentityId = 42),
        )
}
