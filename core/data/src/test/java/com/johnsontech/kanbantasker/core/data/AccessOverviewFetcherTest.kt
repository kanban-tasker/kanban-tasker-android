package com.johnsontech.kanbantasker.core.data

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.network.KanbanApiService
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import com.johnsontech.kanbantasker.core.network.StartupAccessWire
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class AccessOverviewFetcherTest {
    private val api = mockk<KanbanApiService>()
    private val cooldown = AccessRefreshCooldown { 0L }
    private val fetcher = AccessOverviewFetcher(api, NetworkErrorMapper(), cooldown)

    @Test
    fun `changing access waits for the indicated second and respects a subsequent denial`() =
        runTest {
            coEvery { api.billingOverview(true) } throws refreshRequired("1") andThen BillingOverview()
            val read = async { fetcher.fetch(7) { true } }
            advanceTimeBy(1_000)
            coVerify(exactly = 1) { api.billingOverview(true) }
            assertTrue((read.await() as Outcome.Failure).error is AppError.Access)
            coVerify(exactly = 2) { api.billingOverview(true) }
        }

    @Test
    fun `startup uses a fresh decision after a short delay without querying purchases`() =
        runTest {
            coEvery { api.startupAccess(true) } throws refreshRequired("2") andThen StartupAccessWire(true, true)
            assertTrue(fetcher.fetch(7, workspaceOnly = true) { true } is Outcome.Success)
            assertEquals(2_000L, testScheduler.currentTime)
            coVerify(exactly = 2) { api.startupAccess(true) }
            coVerify(exactly = 0) { api.billingOverview(any()) }
        }

    @Test
    fun `missing retry header waits one second and repeated invalidation stops after two reads`() =
        runTest {
            coEvery { api.billingOverview(true) } coAnswers { throw refreshRequired(null) }
            assertTrue((fetcher.fetch(7) { true } as Outcome.Failure).error is AppError.Network)
            assertEquals(1_000L, testScheduler.currentTime)
            coVerify(exactly = 2) { api.billingOverview(true) }
        }

    @Test
    fun `long or invalid server delays never trigger an early second request`() =
        runTest {
            for (header in listOf("60", "bad", "-1")) {
                coEvery { api.billingOverview(true) } throws refreshRequired(header)
                assertTrue((fetcher.fetch(7) { true } as Outcome.Failure).error is AppError.Network)
            }
            assertEquals(0L, testScheduler.currentTime)
            coVerify(exactly = 3) { api.billingOverview(true) }
        }

    @Test
    fun `switching accounts or canceling during the wait suppresses the retry`() =
        runTest {
            coEvery { api.billingOverview(true) } coAnswers { throw refreshRequired("1") }
            var owner = true
            val read = async { fetcher.fetch(7) { owner } }
            runCurrent()
            owner = false
            assertEquals(staleAccountFailure(), read.await())
            val canceled = async { fetcher.fetch(8) { true } }
            runCurrent()
            canceled.cancelAndJoin()
            coVerify(exactly = 2) { api.billingOverview(true) }
        }

    @Test
    fun `a rate limit received while waiting takes precedence over the retry`() =
        runTest {
            coEvery { api.billingOverview(true) } throws refreshRequired("1")
            val read = async { fetcher.fetch(7) { true } }
            runCurrent()
            cooldown.recordFreshResponse(7, AppError.RateLimited(20_000))
            assertEquals(AppError.RateLimited(20_000), (read.await() as Outcome.Failure).error)
            coVerify(exactly = 1) { api.billingOverview(true) }
        }

    private fun refreshRequired(header: String?): HttpException {
        val raw =
            okhttp3.Response
                .Builder()
                .request(Request.Builder().url("https://api.example.test/").build())
                .protocol(Protocol.HTTP_1_1)
                .code(503)
                .message("Service unavailable")
                .apply { if (header != null) header("Retry-After", header) }
                .build()
        val body = """{"code":"billing_access_refresh_required"}""".toResponseBody("application/problem+json".toMediaType())
        return HttpException(Response.error<Unit>(body, raw))
    }

    @Test
    fun `unreadable pacing state fails visibly before making an access request`() =
        runTest {
            val store = mockk<AccessCooldownStore>()
            coEvery { store.read(7) } throws AccessCooldownStorageException()
            val unreadable = AccessOverviewFetcher(api, NetworkErrorMapper(), AccessRefreshCooldown(store) { 1_000L })

            val result = unreadable.fetch(7) { true }

            assertTrue((result as Outcome.Failure).error is AppError.Storage)
            coVerify(exactly = 0) { api.billingOverview(any()) }
        }
}
