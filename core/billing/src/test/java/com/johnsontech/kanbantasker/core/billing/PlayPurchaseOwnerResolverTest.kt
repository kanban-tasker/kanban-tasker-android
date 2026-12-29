@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.johnsontech.kanbantasker.core.billing

import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseContext
import com.johnsontech.kanbantasker.core.model.SessionState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class PlayPurchaseOwnerResolverTest {
    private val state = MutableStateFlow<SessionState>(authenticated(101))
    private val generation = AtomicLong(1)
    private val sessionRepository =
        mockk<SessionRepository> {
            every { state } returns this@PlayPurchaseOwnerResolverTest.state
            every { generation } answers { this@PlayPurchaseOwnerResolverTest.generation.get() }
        }
    private val billingRepository = mockk<BillingRepository>()
    private val resolver = PlayPurchaseOwnerResolver(sessionRepository, billingRepository)

    @Test
    fun `empty Play query skips context without weakening later ownership checks`() =
        runTest {
            assertEquals(null, resolver.captureForRecovery(hasPurchases = false))
            coVerify(exactly = 0) { billingRepository.purchaseContext() }
            coEvery { billingRepository.purchaseContext() } returns Outcome.Success(GooglePlayPurchaseContext("opaque-account"))
            val owner = (resolver.captureForRecovery(hasPurchases = true) as Outcome.Success).value
            assertTrue(resolver.owns(owner))
            generation.incrementAndGet()
            assertFalse(resolver.owns(owner))
            coVerify(exactly = 1) { billingRepository.purchaseContext() }
        }

    @Test
    fun `stable account and session generation capture a purchase owner`() =
        runTest {
            coEvery { billingRepository.purchaseContext() } returns
                Outcome.Success(GooglePlayPurchaseContext("opaque-account"))

            val result = resolver.capture()

            assertTrue(result is Outcome.Success)
            val owner = (result as Outcome.Success).value
            assertEquals(101, owner.accountId)
            assertEquals(1, owner.sessionGeneration)
            assertEquals("opaque-account", owner.obfuscatedAccountId)
            assertTrue(resolver.owns(owner))
        }

    @Test
    fun `account switch while purchase context loads is rejected`() =
        runTest {
            val contextRequest = CompletableDeferred<GooglePlayPurchaseContext>()
            coEvery { billingRepository.purchaseContext() } coAnswers {
                Outcome.Success(contextRequest.await())
            }
            val capture = async { resolver.capture() }
            runCurrent()

            state.value = authenticated(202)
            generation.incrementAndGet()
            contextRequest.complete(GooglePlayPurchaseContext("opaque-account"))

            assertTrue(capture.await() is Outcome.Failure)
        }

    @Test
    fun `same account new session while purchase context loads is rejected`() =
        runTest {
            val contextRequest = CompletableDeferred<GooglePlayPurchaseContext>()
            coEvery { billingRepository.purchaseContext() } coAnswers {
                Outcome.Success(contextRequest.await())
            }
            val capture = async { resolver.capture() }
            runCurrent()

            generation.incrementAndGet()
            contextRequest.complete(GooglePlayPurchaseContext("opaque-account"))

            assertTrue(capture.await() is Outcome.Failure)
        }

    @Test
    fun `captured owner no longer owns work after session changes`() =
        runTest {
            coEvery { billingRepository.purchaseContext() } returns
                Outcome.Success(GooglePlayPurchaseContext("opaque-account"))
            val owner = (resolver.capture() as Outcome.Success).value

            generation.incrementAndGet()

            assertFalse(resolver.owns(owner))
        }

    @Test
    fun `stable session reuses purchase context across recovery retries`() =
        runTest {
            coEvery { billingRepository.purchaseContext() } returns
                Outcome.Success(GooglePlayPurchaseContext("opaque-account"))

            val first = resolver.capture()
            val second = resolver.capture()

            assertTrue(first is Outcome.Success)
            assertEquals(first, second)
            coVerify(exactly = 1) { billingRepository.purchaseContext() }
        }

    @Test
    fun `new session does not reuse the previous purchase context`() =
        runTest {
            coEvery { billingRepository.purchaseContext() } returnsMany
                listOf(
                    Outcome.Success(GooglePlayPurchaseContext("first-context")),
                    Outcome.Success(GooglePlayPurchaseContext("second-context")),
                )

            val first = (resolver.capture() as Outcome.Success).value
            generation.incrementAndGet()
            val second = (resolver.capture() as Outcome.Success).value

            assertEquals("first-context", first.obfuscatedAccountId)
            assertEquals("second-context", second.obfuscatedAccountId)
            coVerify(exactly = 2) { billingRepository.purchaseContext() }
        }

    private companion object {
        fun authenticated(accountId: Int): SessionState.Authenticated =
            SessionState.Authenticated(
                AuthUser(accountId, "User $accountId", "user$accountId@example.test"),
            )
    }
}
