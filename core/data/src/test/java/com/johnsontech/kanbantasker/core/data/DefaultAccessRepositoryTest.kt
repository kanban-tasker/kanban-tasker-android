package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingAiCredits
import com.johnsontech.kanbantasker.core.model.BillingEntitlements
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.StartupAccessWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultAccessRepositoryTest {
    @Test
    fun `shared startup access grants workspaces without manufacturing a plan or credits`() =
        runTest {
            val fixture = Fixture(this)
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.api.startupAccess(refresh = true) } coAnswers {
                release.await()
                StartupAccessWire(true, true)
            }
            val app = async { fixture.repository.refreshWorkspaceAccess() }
            val widget = async { fixture.repository.refreshWorkspaceAccess() }
            runCurrent()
            assertEquals(AccessState.Loading, fixture.repository.state.value)
            release.complete(Unit)
            assertTrue(app.await() is Outcome.Success)
            assertTrue(widget.await() is Outcome.Success)
            assertEquals(AccessState.Granted(null), fixture.repository.state.value)
            coVerify(exactly = 1) { fixture.api.startupAccess(refresh = true) }
            coVerify(exactly = 0) { fixture.api.billingOverview(any()) }
        }

    @Test
    fun `sign out during startup cancels the joined overview without granting access`() =
        runTest {
            val fixture = Fixture(this)
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.api.startupAccess(true) } coAnswers {
                release.await()
                StartupAccessWire(true, true)
            }
            val startup = async { fixture.repository.refreshWorkspaceAccess() }
            val details = async { fixture.repository.refresh() }
            runCurrent()
            fixture.retiring = true
            release.complete(Unit)
            assertTrue(startup.await() is Outcome.Failure)
            assertTrue(details.await() is Outcome.Failure)
            assertTrue(fixture.repository.state.value !is AccessState.Granted)
            coVerify(exactly = 0) { fixture.api.billingOverview(any()) }
        }

    @Test
    fun `full reads requested during admission wait and share a real overview`() =
        runTest {
            val fixture = Fixture(this)
            val release = CompletableDeferred<Unit>()
            val paid = allowedOverview().copy(aiCredits = BillingAiCredits(totalRemaining = 500))
            coEvery { fixture.api.startupAccess(true) } coAnswers {
                release.await()
                StartupAccessWire(true, true)
            }
            coEvery { fixture.api.billingOverview(true) } returns paid
            val startup = async { fixture.repository.refreshWorkspaceAccess() }
            val plan = async { fixture.repository.refresh() }
            val credits = async { fixture.repository.refresh() }
            runCurrent()
            coVerify(exactly = 0) { fixture.api.billingOverview(any()) }
            release.complete(Unit)
            assertTrue(startup.await() is Outcome.Success)
            assertEquals(Outcome.Success(paid), plan.await())
            assertEquals(Outcome.Success(paid), credits.await())
            assertEquals(AccessState.Granted(paid), fixture.repository.state.value)
            coVerify(exactly = 1) { fixture.api.billingOverview(true) }
        }

    @Test
    fun `widget recheck refreshes rather than replacing a loaded balance with unknown details`() =
        runTest {
            val fixture = Fixture(this)
            val updated = allowedOverview().copy(aiCredits = BillingAiCredits(totalRemaining = 317))
            coEvery { fixture.api.billingOverview(true) } returns allowedOverview() andThen updated
            assertTrue(fixture.repository.refresh() is Outcome.Success)
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Success)
            assertEquals(AccessState.Granted(updated), fixture.repository.state.value)
            coVerify(exactly = 0) { fixture.api.startupAccess(any()) }
        }

    @Test
    fun `startup joins an active full check and honors revocation`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.startupAccess(true) } returns StartupAccessWire(true, true)
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Success)
            val initial = fixture.repository.generation
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.api.billingOverview(true) } coAnswers {
                release.await()
                BillingOverview()
            }
            val full = async { fixture.repository.refresh() }
            val admission = async { fixture.repository.refreshWorkspaceAccess() }
            runCurrent()
            release.complete(Unit)
            assertTrue(full.await() is Outcome.Failure)
            assertTrue(admission.await() is Outcome.Failure)
            assertTrue(fixture.repository.state.value is AccessState.Denied)
            assertTrue(fixture.repository.generation > initial)
            coVerify(exactly = 1) { fixture.api.startupAccess(true) }
        }

    @Test
    fun `a structured 404 cannot trigger legacy admission while a missing route still can`() =
        runTest {
            val cases =
                mapOf(
                    "" to true,
                    """{"status":404,"title":"Not Found","traceId":"test"}""" to true,
                    """{"status":404,"title":"Not Found","billingState":"unavailable"}""" to false,
                    """{"status":404,"detail":"Workspace not found","code":"workspace_missing"}""" to false,
                )
            for ((body, missing) in cases) {
                val fixture = Fixture(this)
                val error = HttpException(Response.error<Unit>(404, body.toResponseBody("application/problem+json".toMediaType())))
                coEvery { fixture.api.startupAccess(true) } throws error
                coEvery { fixture.api.billingOverview(true) } returns allowedOverview()
                val outcome = fixture.repository.refreshWorkspaceAccess()
                assertEquals(missing, outcome is Outcome.Success)
                assertEquals(missing, fixture.repository.state.value is AccessState.Granted)
                coVerify(exactly = if (missing) 1 else 0) { fixture.api.billingOverview(true) }
            }
        }

    @Test
    fun `a missing startup endpoint rolls back to a forced full check`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.startupAccess(true) } throws httpError(404)
            coEvery { fixture.api.billingOverview(true) } returns allowedOverview() andThen BillingOverview()
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Success)
            assertEquals(AccessState.Granted(allowedOverview()), fixture.repository.state.value)
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Failure)
            assertTrue(fixture.repository.state.value is AccessState.Denied)
            coVerify(exactly = 2) { fixture.api.billingOverview(true) }
        }

    @Test
    fun `disabled development billing still requires the previous explicit workspace entitlement`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.startupAccess(true) } returns StartupAccessWire(true, false)
            coEvery { fixture.api.billingOverview(true) } returns BillingOverview() andThen allowedOverview()
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Failure)
            assertTrue(fixture.repository.state.value is AccessState.Denied)
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Success)
            assertEquals(AccessState.Granted(allowedOverview()), fixture.repository.state.value)
            coVerify(exactly = 2) { fixture.api.startupAccess(true) }
            coVerify(exactly = 2) { fixture.api.billingOverview(true) }
        }

    @Test
    fun `startup denial and outages cannot fall back to full or cached access`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.startupAccess(true) } returns StartupAccessWire(true, true)
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Success)
            coEvery { fixture.api.startupAccess(true) } returns StartupAccessWire(false, true)
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Failure)
            assertTrue(fixture.repository.state.value is AccessState.Denied)
            coEvery { fixture.api.startupAccess(true) } returns StartupAccessWire(false, false)
            assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Failure)
            assertTrue(fixture.repository.state.value is AccessState.Denied)
            for (code in listOf(401, 402, 403, 503)) {
                coEvery { fixture.api.startupAccess(true) } coAnswers { throw httpError(code) }
                assertTrue(fixture.repository.refreshWorkspaceAccess() is Outcome.Failure)
                assertFalse(fixture.repository.state.value is AccessState.Granted)
            }
            coVerify(exactly = 0) { fixture.api.billingOverview(any()) }
        }

    @Test
    fun `startup and full refresh share the same account cooldown`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.startupAccess(true) } throws rateLimited()
            assertTrue((fixture.repository.refreshWorkspaceAccess() as Outcome.Failure).error is AppError.RateLimited)
            assertTrue((fixture.repository.refresh() as Outcome.Failure).error is AppError.RateLimited)
            coVerify(exactly = 0) { fixture.api.billingOverview(any()) }
            coVerify(exactly = 1) { fixture.api.startupAccess(true) }
        }

    @Test
    fun `replaced session cannot grant or trigger a rollback request on the new account`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.startupAccess(true) } coAnswers {
                fixture.authenticate(18)
                throw httpError(404)
            }
            assertTrue((fixture.repository.refreshWorkspaceAccess() as Outcome.Failure).error is AppError.Authentication)
            assertFalse(fixture.repository.state.value is AccessState.Granted)
            coVerify(exactly = 0) { fixture.api.billingOverview(any()) }
        }

    @Test fun `scoped refresh rejects replaced owner before private reads or state mutation`() =
        runTest {
            val fixture = Fixture(this)
            fixture.authenticate(17)
            val before = fixture.repository.state.value
            assertTrue(fixture.repository.refreshForSession(17, 1) is Outcome.Failure)
            assertTrue(fixture.repository.refreshForSession(18, 2) is Outcome.Failure)
            assertEquals(before, fixture.repository.state.value)
            coVerify(exactly = 0) { fixture.api.billingOverview(refresh = true) }
            coEvery { fixture.api.billingOverview(refresh = true) } returns allowedOverview()
            assertTrue(fixture.repository.refreshForSession(17, 2) is Outcome.Success)
            coVerify(exactly = 1) { fixture.api.billingOverview(refresh = true) }
        }

    @Test fun `scoped refresh stays pinned when replacement occurs before async dispatch`() =
        runTest {
            val fixture = Fixture(this)
            val pending = async(start = CoroutineStart.UNDISPATCHED) { fixture.repository.refreshForSession(17, 1) }
            fixture.authenticate(17)
            runCurrent()
            assertTrue(pending.await() is Outcome.Failure)
            coVerify(exactly = 0) { fixture.api.billingOverview(refresh = true) }
            assertFalse(fixture.repository.state.value is AccessState.Granted)
        }

    @Test
    fun `same-account reauthentication during 429 retains captured account cooldown`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.billingOverview(refresh = true) } coAnswers {
                fixture.authenticate(17)
                throw rateLimited()
            }
            assertTrue((fixture.repository.refresh() as Outcome.Failure).error is AppError.Authentication)
            assertTrue((fixture.repository.refresh() as Outcome.Failure).error is AppError.RateLimited)
            coVerify(exactly = 1) { fixture.api.billingOverview(refresh = true) }
            fixture.nowMillis = 59_900
            assertEquals(100L, ((fixture.repository.refresh() as Outcome.Failure).error as AppError.RateLimited).retryAfterMillis)
            fixture.nowMillis = 60_000
            coEvery { fixture.api.billingOverview(refresh = true) } returns allowedOverview()
            assertTrue(fixture.repository.refresh() is Outcome.Success)
        }

    @Test
    fun `account change during network failure prevents stale retry`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.billingOverview(refresh = true) } coAnswers {
                fixture.authenticate(18)
                throw IOException("connection interrupted")
            }

            assertTrue((fixture.repository.refresh() as Outcome.Failure).error is AppError.Authentication)
            coVerify(exactly = 1) { fixture.api.billingOverview(refresh = true) }
            assertFalse(fixture.repository.state.value is AccessState.Granted)
            coEvery { fixture.api.billingOverview(refresh = true) } returns allowedOverview()
            assertTrue(fixture.repository.refresh() is Outcome.Success)
        }

    @Test
    fun `concurrent 429 callers share one rejection and stay locked until a fresh successful check`() =
        runTest {
            val fixture = Fixture(this)
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.api.billingOverview(refresh = true) } coAnswers {
                release.await()
                throw rateLimited()
            }
            val first = async { fixture.repository.refresh() }
            val second = async { fixture.repository.refresh() }
            runCurrent()
            release.complete(Unit)
            assertTrue((first.await() as Outcome.Failure).error is AppError.RateLimited)
            assertTrue((second.await() as Outcome.Failure).error is AppError.RateLimited)
            assertTrue(fixture.repository.state.value is AccessState.Unavailable)
            coVerify(exactly = 1) { fixture.api.billingOverview(refresh = true) }
        }

    @Test
    fun `late old-account 429 does not lock or throttle a new account`() =
        runTest {
            val fixture = Fixture(this)
            val release = CompletableDeferred<Unit>()
            coEvery { fixture.api.billingOverview(refresh = true) } coAnswers {
                release.await()
                throw rateLimited()
            }
            val oldRequest = async { fixture.repository.refresh() }
            runCurrent()
            fixture.authenticate(18)
            coEvery { fixture.api.billingOverview(refresh = true) } returns allowedOverview()
            assertTrue(fixture.repository.refresh() is Outcome.Success)
            release.complete(Unit)
            assertTrue((oldRequest.await() as Outcome.Failure).error is AppError.Authentication)
            assertTrue(fixture.repository.state.value is AccessState.Granted)
            assertTrue(fixture.repository.refresh() is Outcome.Success)
        }

    @Test
    fun `429 does not retry and shared cooldown blocks manual calls until expiry`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.billingOverview(refresh = true) } throws rateLimited() andThen allowedOverview()

            assertTrue((fixture.repository.refresh() as Outcome.Failure).error is AppError.RateLimited)
            assertTrue(fixture.repository.state.value is AccessState.Unavailable)
            repeat(3) { assertTrue((fixture.repository.refresh() as Outcome.Failure).error is AppError.RateLimited) }
            coVerify(exactly = 1) { fixture.api.billingOverview(refresh = true) }

            fixture.nowMillis = 60_000
            assertTrue(fixture.repository.refresh() is Outcome.Success)
            assertTrue(fixture.repository.state.value is AccessState.Granted)
            coVerify(exactly = 2) { fixture.api.billingOverview(refresh = true) }
        }

    @Test
    fun `cooldown survives same-account reauthentication but does not block another account`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.billingOverview(refresh = true) } throws rateLimited() andThen allowedOverview()
            fixture.repository.refresh()
            fixture.repository.clear()
            fixture.authenticate(17)
            assertTrue((fixture.repository.refresh() as Outcome.Failure).error is AppError.RateLimited)
            coVerify(exactly = 1) { fixture.api.billingOverview(refresh = true) }

            fixture.authenticate(18)
            assertTrue(fixture.repository.refresh() is Outcome.Success)
            fixture.authenticate(17)
            assertTrue((fixture.repository.refresh() as Outcome.Failure).error is AppError.RateLimited)
            assertTrue(fixture.repository.state.value is AccessState.Unavailable)
            coVerify(exactly = 2) { fixture.api.billingOverview(refresh = true) }
        }

    @Test
    fun `concurrent refreshes for the same authority share one request`() =
        runTest {
            val fixture = Fixture(this)
            val requestStarted = CompletableDeferred<Unit>()
            val releaseResponse = CompletableDeferred<Unit>()
            coEvery { fixture.api.billingOverview(refresh = true) } coAnswers {
                requestStarted.complete(Unit)
                releaseResponse.await()
                allowedOverview()
            }

            val foreground = async { fixture.repository.refresh() }
            requestStarted.await()
            val widget = async { fixture.repository.refresh() }
            runCurrent()

            coVerify(exactly = 1) { fixture.api.billingOverview(refresh = true) }
            releaseResponse.complete(Unit)

            assertTrue(foreground.await() is Outcome.Success)
            assertTrue(widget.await() is Outcome.Success)
            assertTrue(fixture.repository.state.value is AccessState.Granted)
            coVerify(exactly = 1) { fixture.api.billingOverview(refresh = true) }
        }

    @Test
    fun `real session change rejects an in flight access response`() =
        runTest {
            val fixture = Fixture(this)
            val requestStarted = CompletableDeferred<Unit>()
            val releaseResponse = CompletableDeferred<Unit>()
            coEvery { fixture.api.billingOverview(refresh = true) } coAnswers {
                requestStarted.complete(Unit)
                releaseResponse.await()
                allowedOverview()
            }

            val refresh = async { fixture.repository.refresh() }
            requestStarted.await()
            fixture.authenticate(accountId = 18)
            releaseResponse.complete(Unit)

            val outcome = refresh.await()
            assertTrue(outcome is Outcome.Failure && outcome.error is AppError.Authentication)
            assertFalse(fixture.repository.state.value is AccessState.Granted)
        }

    @Test
    fun `same-authority revalidation keeps an existing grant current`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.billingOverview(refresh = true) } returns allowedOverview()
            assertTrue(fixture.repository.refresh() is Outcome.Success)
            val grantedGeneration = fixture.repository.generation
            val requestStarted = CompletableDeferred<Unit>()
            val releaseResponse = CompletableDeferred<Unit>()
            coEvery { fixture.api.billingOverview(refresh = true) } coAnswers {
                requestStarted.complete(Unit)
                releaseResponse.await()
                allowedOverview()
            }

            val revalidation = async { fixture.repository.refresh() }
            requestStarted.await()

            assertTrue(fixture.repository.state.value is AccessState.Granted)
            assertEquals(grantedGeneration, fixture.repository.generation)
            releaseResponse.complete(Unit)
            assertTrue(revalidation.await() is Outcome.Success)
            assertEquals(grantedGeneration, fixture.repository.generation)
        }

    @Test
    fun `new session authority hides the previous grant before revalidation completes`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.billingOverview(refresh = true) } returns allowedOverview()
            assertTrue(fixture.repository.refresh() is Outcome.Success)
            val previousGeneration = fixture.repository.generation
            fixture.authenticate(accountId = 18)
            val requestStarted = CompletableDeferred<Unit>()
            val releaseResponse = CompletableDeferred<Unit>()
            coEvery { fixture.api.billingOverview(refresh = true) } coAnswers {
                requestStarted.complete(Unit)
                releaseResponse.await()
                allowedOverview()
            }

            val revalidation = async { fixture.repository.refresh() }
            requestStarted.await()

            assertTrue(fixture.repository.state.value is AccessState.Loading)
            assertTrue(fixture.repository.generation > previousGeneration)
            releaseResponse.complete(Unit)
            assertTrue(revalidation.await() is Outcome.Success)
            assertTrue(fixture.repository.state.value is AccessState.Granted)
        }

    @Test
    fun `retryable authoritative failure retries once before invalidating access`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.billingOverview(refresh = true) } throws
                IOException("temporary timeout") andThen
                allowedOverview()

            val outcome = fixture.repository.refresh()

            assertTrue(outcome is Outcome.Success)
            assertTrue(fixture.repository.state.value is AccessState.Granted)
            coVerify(exactly = 2) { fixture.api.billingOverview(refresh = true) }
        }

    @Test
    fun `repeated authoritative failure still fails closed`() =
        runTest {
            val fixture = Fixture(this)
            coEvery { fixture.api.billingOverview(refresh = true) } throws IOException("Billing unavailable")

            val outcome = fixture.repository.refresh()

            assertTrue(outcome is Outcome.Failure && outcome.error is AppError.Network)
            assertTrue(fixture.repository.state.value is AccessState.Unavailable)
            coVerify(exactly = 2) { fixture.api.billingOverview(refresh = true) }
        }

    private class Fixture(
        scope: CoroutineScope,
    ) {
        var nowMillis = 0L
        private val sessionState = MutableStateFlow<SessionState>(SessionState.Authenticated(user(17), 1L))
        private var sessionGeneration = 1L
        var retiring = false
        private val session =
            mockk<SessionRepository> {
                every { state } returns sessionState
                every { generation } answers { sessionGeneration }
                every { retiringGeneration } answers { if (retiring) sessionGeneration else null }
            }
        val api = mockk<KanbanApiService>()
        private val cooldown = AccessRefreshCooldown { nowMillis }
        val repository =
            DefaultAccessRepository(
                sessionRepository = session,
                overviewFetcher = AccessOverviewFetcher(api, NetworkErrorMapper(), cooldown),
                applicationScope = scope,
            )

        fun authenticate(accountId: Int) {
            sessionGeneration += 1
            sessionState.value = SessionState.Authenticated(user(accountId), sessionGeneration)
        }
    }

    private companion object {
        fun rateLimited() = httpError(429)

        fun httpError(code: Int) = HttpException(Response.error<Unit>(code, "{}".toResponseBody("application/problem+json".toMediaType())))

        fun user(id: Int) = AuthUser(id, "User $id", "user$id@example.com")

        fun allowedOverview() =
            BillingOverview(
                entitlements =
                    BillingEntitlements(
                        productCode = "kanban_tasker",
                        accountId = "account",
                        subscriptionStatus = "active",
                        features = mapOf("workspace_access" to JsonPrimitive(true)),
                    ),
            )
    }
}
