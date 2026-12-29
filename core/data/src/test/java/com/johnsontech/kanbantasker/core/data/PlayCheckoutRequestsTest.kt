@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.AccessRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AccessState
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseContext
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.GooglePlayPurchaseVerifyResponseWire
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class PlayCheckoutRequestsTest {
    private val sessionState = MutableStateFlow(authenticated(7))
    private val session =
        mockk<SessionRepository> {
            every { state } returns sessionState
            every { generation } returns 1
        }
    private val access =
        mockk<AccessRepository> {
            every { state } returns MutableStateFlow(AccessState.Granted(BillingOverview()))
            every { generation } returns 1
        }
    private val api = mockk<KanbanApiService>()
    private val environment = EnvironmentConfig("development", "http://localhost/", "http://localhost/", "test", "test", true)
    private val store = mockk<AccessCooldownStore>()
    private val deadlines = mutableMapOf<Int, Long>()
    private var now = 1_000L

    init {
        coEvery { store.read(any()) } answers { deadlines[firstArg<Int>()] }
        coEvery { store.write(any(), any()) } answers { deadlines[firstArg()] = secondArg() }
    }

    @Test
    fun `verification Retry-After paces context and proofs across refresh and restart without extending the deadline`() =
        runTest {
            val repository = newRepository()
            coEvery { api.verifyGooglePlayPurchase(any()) } throws throttled() andThen inactive()
            coEvery { api.googlePlayPurchaseContext() } returns GooglePlayPurchaseContext("owner")
            coEvery { access.refresh() } returns Outcome.Success(BillingOverview())

            assertEquals(17_000L, remaining(repository.verify()))
            now += 5_000
            assertEquals(12_000L, remaining(repository.purchaseContext()))
            val restarted = newRepository()
            assertEquals(12_000L, remaining(restarted.verify()))
            assertTrue(restarted.refresh() is Outcome.Success)
            coVerify(exactly = 1) { api.verifyGooglePlayPurchase(any()) }
            coVerify(exactly = 0) { api.googlePlayPurchaseContext() }

            sessionState.value = authenticated(8)
            assertTrue(restarted.purchaseContext() is Outcome.Success)
            sessionState.value = authenticated(7)
            now += 11_999
            assertEquals(1L, remaining(restarted.purchaseContext()))
            now++
            val verified = (restarted.verify() as Outcome.Success).value
            assertFalse(verified.subscriptionEntitled)
            assertTrue(restarted.purchaseContext() is Outcome.Success)
            coVerify(exactly = 2) { api.verifyGooglePlayPurchase(any()) }
            coVerify(exactly = 2) { api.googlePlayPurchaseContext() }
            coVerify(exactly = 1) { store.write(7, 18_000L) }
        }

    @Test
    fun `context throttling also prevents a queued proof from being submitted`() =
        runTest {
            val repository = newRepository()
            val waiting = CompletableDeferred<Unit>()
            coEvery { api.googlePlayPurchaseContext() } coAnswers {
                waiting.await()
                throw throttled()
            }
            val context = async { repository.purchaseContext() }
            val queued = async { repository.verify() }
            runCurrent()
            waiting.complete(Unit)
            assertEquals(17_000L, remaining(context.await()))
            assertEquals(17_000L, remaining(queued.await()))
            coVerify(exactly = 0) { api.verifyGooglePlayPurchase(any()) }
        }

    @Test
    fun `replacement session cannot dispatch a queued proof from the previous owner`() =
        runTest {
            val repository = newRepository()
            val waiting = CompletableDeferred<GooglePlayPurchaseContext>()
            coEvery { api.googlePlayPurchaseContext() } coAnswers { waiting.await() }
            val context = async { repository.purchaseContext() }
            val queued = async { repository.verify() }
            runCurrent()
            sessionState.value = authenticated(8)
            waiting.complete(GooglePlayPurchaseContext("previous"))
            assertTrue((context.await() as Outcome.Failure).error is AppError.Authentication)
            assertTrue((queued.await() as Outcome.Failure).error is AppError.Authentication)
            coVerify(exactly = 0) { api.verifyGooglePlayPurchase(any()) }
        }

    @Test
    fun `authorization failures do not establish a checkout cooldown`() =
        runTest {
            val repository = newRepository()
            coEvery { api.verifyGooglePlayPurchase(any()) } throws HttpException(Response.error<Unit>(403, "{}".toResponseBody()))
            coEvery { api.googlePlayPurchaseContext() } returns GooglePlayPurchaseContext("owner")
            assertTrue((repository.verify() as Outcome.Failure).error is AppError.Access)
            assertTrue(repository.purchaseContext() is Outcome.Success)
            coVerify(exactly = 0) { store.write(any(), any()) }
        }

    private fun TestScope.newRepository(): DefaultBillingRepository {
        val support = RepositorySupport(session, access, environment, NetworkErrorMapper())
        val checkout = PlayCheckoutRequests(support, AccessRefreshCooldown(store) { now })
        return DefaultBillingRepository(access, api, support, checkout, backgroundScope)
    }

    private suspend fun DefaultBillingRepository.verify() = verifyPurchase("proof", "monthly", PlayProductType.SUBSCRIPTION)

    private fun remaining(result: Outcome<*>) = ((result as Outcome.Failure).error as AppError.RateLimited).retryAfterMillis

    private fun authenticated(id: Int) = SessionState.Authenticated(AuthUser(id, "Tester", "tester@example.test"))

    private fun throttled(): HttpException {
        val response =
            okhttp3.Response
                .Builder()
                .request(Request.Builder().url("https://example.test/").build())
                .protocol(Protocol.HTTP_1_1)
                .code(429)
                .message("Too many requests")
                .header("Retry-After", "17")
                .build()
        return HttpException(Response.error<Any>("{}".toResponseBody(), response))
    }

    private fun inactive() =
        GooglePlayPurchaseVerifyResponseWire(
            provider = "google_play",
            productCode = "test",
            planCode = "personal",
            productId = "monthly",
            status = "verified",
            fulfilled = false,
            subscriptionEntitled = false,
            finalizationStatus = "not_required",
        )
}
