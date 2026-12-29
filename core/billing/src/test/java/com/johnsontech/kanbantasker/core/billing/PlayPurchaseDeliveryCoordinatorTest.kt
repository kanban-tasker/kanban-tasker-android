@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.johnsontech.kanbantasker.core.billing

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.AuthUser
import com.johnsontech.kanbantasker.core.model.BillingOverview
import com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseResult
import com.johnsontech.kanbantasker.core.model.PlayProductType
import com.johnsontech.kanbantasker.core.model.SessionState
import com.johnsontech.kanbantasker.core.network.NetworkErrorMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.util.concurrent.atomic.AtomicLong

class PlayPurchaseDeliveryCoordinatorTest {
    private val outbox = FakePlayPurchaseOutbox()
    private val billingRepository = mockk<BillingRepository>()
    private val sessionState = MutableStateFlow<SessionState>(authenticated(101))
    private val sessionGeneration = AtomicLong(1)
    private val sessionRepository =
        mockk<SessionRepository> {
            every { state } returns sessionState
            every { generation } answers { sessionGeneration.get() }
        }
    private val environment =
        EnvironmentConfig(
            name = "development",
            apiBaseUrl = "http://localhost/",
            webBaseUrl = "http://localhost/",
            applicationId = "test",
            versionName = "test",
            playBillingEnabled = false,
        )
    private val coordinator =
        PlayPurchaseDeliveryCoordinator(
            outbox,
            billingRepository,
            sessionRepository,
            environment,
            NoOpTestGate,
        )

    @Before
    fun configureRefresh() {
        coEvery { billingRepository.refresh() } returns Outcome.Success(BillingOverview())
    }

    @Test
    fun `delivery reports scoped outbox activity even after removing a voided purchase`() =
        runTest {
            outbox.values += pending("wrong-environment", environment = "staging")
            outbox.values += pending("wrong-account", accountId = 202)
            assertFalse(coordinator.deliverPending(refreshOverview = false))

            outbox.values += pending("voided", productId = "ai_credits_500")
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns
                Outcome.Failure(AppError.Conflict("Already voided", "google_play_purchase_voided"))
            assertTrue(coordinator.deliverPending(refreshOverview = false))
            assertFalse(coordinator.deliverPending(refreshOverview = false))
            coVerify(exactly = 1) { billingRepository.verifyPurchase("voided", "ai_credits_500", PlayProductType.ONE_TIME) }
            coVerify(exactly = 0) { billingRepository.refresh() }
        }

    @Test
    fun `delivery verifies only the current environment and account in creation order`() =
        runTest {
            outbox.values +=
                listOf(
                    pending("wrong-environment", environment = "staging", createdAt = 1),
                    pending("wrong-account", accountId = 202, createdAt = 2),
                    pending("second", createdAt = 20),
                    pending("first", createdAt = 10),
                )
            val verified = mutableListOf<String>()
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } coAnswers {
                verified += firstArg<String>()
                Outcome.Success(finalized())
            }

            coordinator.deliverPending()

            assertEquals(listOf("first", "second"), verified)
            assertEquals(setOf("first", "second"), outbox.incremented.toSet())
            assertTrue(outbox.values.any { it.purchaseToken == "wrong-environment" })
            assertTrue(outbox.values.any { it.purchaseToken == "wrong-account" })
            assertFalse(outbox.values.any { it.purchaseToken == "first" || it.purchaseToken == "second" })
        }

    @Test
    fun `delivery removes purchases after durable fulfillment acceptance`() =
        runTest {
            outbox.values +=
                listOf(
                    pending("consumed", productId = "credits"),
                    pending("acknowledged", productId = "subscription"),
                    pending("server-finalizing", productId = "accepted"),
                    pending("not-accepted", productId = "pending"),
                    pending("not-fulfilled", productId = "unfulfilled"),
                    pending("failed", productId = "failure"),
                )
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } coAnswers {
                when (firstArg<String>()) {
                    "consumed" -> Outcome.Success(finalized("consumed"))
                    "acknowledged" -> Outcome.Success(finalized("ACKNOWLEDGED"))
                    "server-finalizing" -> Outcome.Success(finalized("pending"))
                    "not-accepted" -> Outcome.Success(finalized("pending", fulfilled = false))
                    "not-fulfilled" -> Outcome.Success(finalized("consumed", fulfilled = false))
                    else -> Outcome.Failure(AppError.Network("temporary"))
                }
            }
            val delivered = mutableListOf<String>()
            val deferred = mutableListOf<String>()

            coordinator.deliverPending(
                callbacks =
                    PlayPurchaseDeliveryCallbacks(
                        onDelivered = { delivered += it.productId },
                        onDeferred = { purchase, _ -> deferred += purchase.productId },
                    ),
            )

            assertEquals(listOf("credits", "subscription", "accepted"), delivered)
            assertEquals(listOf("pending", "unfulfilled", "failure"), deferred)
            assertEquals(setOf("not-accepted", "not-fulfilled", "failed"), outbox.values.map { it.purchaseToken }.toSet())
            assertEquals(6, outbox.incremented.size)
        }

    @Test
    fun `accepted subscription pending server acknowledgement is delivered once`() =
        runTest {
            outbox.values += pendingSubscription("subscription", "personal_monthly")
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns
                Outcome.Success(
                    finalized(
                        status = "pending",
                        fulfilled = true,
                        subscriptionEntitled = true,
                    ),
                )
            val delivered = mutableListOf<String>()

            coordinator.deliverPending(
                refreshOverview = false,
                callbacks = PlayPurchaseDeliveryCallbacks(onDelivered = { delivered += it.productId }),
            )
            coordinator.deliverPending(
                refreshOverview = false,
                callbacks = PlayPurchaseDeliveryCallbacks(onDelivered = { delivered += it.productId }),
            )

            assertEquals(listOf("personal_monthly"), delivered)
            assertTrue(outbox.values.isEmpty())
            coVerify(exactly = 1) { billingRepository.verifyPurchase("subscription", "personal_monthly", PlayProductType.SUBSCRIPTION) }
        }

    @Test
    fun `rate limited acknowledged subscription retains proof until inactive status is confirmed`() =
        runTest {
            val proof = pendingSubscription("expired-subscription", "personal_monthly").copy(reconciliationOnly = true)
            outbox.values += proof
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns
                Outcome.Failure(AppError.RateLimited(17_000)) andThen
                Outcome.Success(finalized(status = "not_required", fulfilled = false, subscriptionEntitled = false))
            val events = mutableListOf<String>()
            val callbacks =
                PlayPurchaseDeliveryCallbacks(
                    onReconciliationThrottled = { product, delay -> events += "$product:$delay" },
                    onDelivered = { events += "active" },
                    onSubscriptionInactive = { events += "inactive" },
                    onDeferred = { _, _ -> events += "deferred" },
                )

            coordinator.deliverPending(callbacks = callbacks)
            assertEquals(listOf(proof), outbox.values)
            assertEquals(listOf("personal_monthly:17000", "deferred"), events)
            coordinator.deliverPending(callbacks = callbacks)
            assertTrue(outbox.values.isEmpty())
            assertEquals(listOf("personal_monthly:17000", "deferred", "inactive"), events)
        }

    @Test
    fun `finalized inactive subscription is removed without reporting active delivery`() =
        runTest {
            outbox.values +=
                pendingSubscription(
                    token = "expired-subscription",
                    productId = "personal_monthly",
                )
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns
                Outcome.Success(
                    finalized(
                        status = "acknowledged",
                        fulfilled = false,
                        subscriptionEntitled = false,
                    ),
                )
            val delivered = mutableListOf<String>()
            val inactive = mutableListOf<String>()

            coordinator.deliverPending(
                callbacks =
                    PlayPurchaseDeliveryCallbacks(
                        onDelivered = { delivered += it.productId },
                        onSubscriptionInactive = { inactive += it.productId },
                    ),
            )

            assertTrue(delivered.isEmpty())
            assertEquals(listOf("personal_monthly"), inactive)
            assertTrue(outbox.values.isEmpty())
        }

    @Test
    fun `session generation change during verification retains purchase and skips refresh`() =
        runTest {
            outbox.values += pending("in-flight")
            val verification = CompletableDeferred<GooglePlayPurchaseResult>()
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } coAnswers {
                Outcome.Success(verification.await())
            }
            val delivery = async { coordinator.deliverPending() }
            runCurrent()

            sessionGeneration.incrementAndGet()
            verification.complete(finalized())
            delivery.await()

            assertTrue(outbox.values.any { it.purchaseToken == "in-flight" })
            assertEquals(listOf("in-flight"), outbox.incremented)
            coVerify(exactly = 0) { billingRepository.refresh() }
        }

    @Test
    fun `empty outbox does not trigger an unrelated billing refresh`() =
        runTest {
            coordinator.deliverPending()

            coVerify(exactly = 0) { billingRepository.refresh() }
        }

    @Test
    fun `durable quarantine removes only the matching delivery and asks for support`() =
        runTest {
            outbox.values += listOf(pending("quarantined", productId = "ai_credits_500"), pending("temporary"))
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } coAnswers {
                if (firstArg<String>() == "quarantined") {
                    Outcome.Failure(
                        AppError.Conflict(
                            "Support is required.",
                            "google_play_purchase_quarantined",
                        ),
                    )
                } else {
                    Outcome.Failure(AppError.Network("temporary"))
                }
            }
            val support = mutableListOf<String>()

            coordinator.deliverPending(callbacks = PlayPurchaseDeliveryCallbacks(onNeedsSupport = support::add))

            assertEquals(listOf("ai_credits_500"), support)
            assertEquals(listOf("temporary"), outbox.values.map(PendingPlayPurchase::purchaseToken))
        }

    @Test
    fun `durable void removes only the matching delivery and reports terminal cancellation`() =
        runTest {
            outbox.values += listOf(pending("voided", productId = "ai_credits_500"), pending("temporary"))
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } coAnswers {
                if (firstArg<String>() == "voided") {
                    Outcome.Failure(
                        AppError.Conflict(
                            "Google Play canceled this purchase.",
                            "google_play_purchase_voided",
                        ),
                    )
                } else {
                    Outcome.Failure(AppError.Network("temporary"))
                }
            }
            val voided = mutableListOf<String>()
            val support = mutableListOf<String>()

            coordinator.deliverPending(
                callbacks =
                    PlayPurchaseDeliveryCallbacks(
                        onVoided = voided::add,
                        onNeedsSupport = support::add,
                    ),
            )

            assertEquals(listOf("ai_credits_500"), voided)
            assertTrue(support.isEmpty())
            assertEquals(listOf("temporary"), outbox.values.map(PendingPlayPurchase::purchaseToken))
        }

    @Test
    fun `mapped Play lock contention retains delivery on service unavailable and legacy conflict`() =
        runTest {
            val purchase = pendingSubscription("busy", "personal_monthly")
            outbox.values += purchase
            val mapper = NetworkErrorMapper()
            for (status in listOf(503, 409, 502)) {
                val body = """{"status":$status,"detail":"Already being processed.","code":"google_play_operation_busy"}"""
                val response = Response.error<Unit>(status, body.toResponseBody("application/problem+json".toMediaType()))
                val error = mapper.map(HttpException(response))
                coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns Outcome.Failure(error)
                val deferred = mutableListOf<PlayPurchaseDeferralReason>()

                coordinator.deliverPending(
                    refreshOverview = false,
                    callbacks = PlayPurchaseDeliveryCallbacks(onDeferred = { _, reason -> deferred += reason }),
                )

                val expected =
                    if (status == 502) PlayPurchaseDeferralReason.TRANSIENT_FAILURE else PlayPurchaseDeferralReason.SERVER_PROCESSING
                assertEquals("HTTP $status", listOf(expected), deferred)
                assertEquals(listOf(purchase), outbox.values)
            }
            coVerify(exactly = 3) { billingRepository.verifyPurchase("busy", "personal_monthly", PlayProductType.SUBSCRIPTION) }
            coVerify(exactly = 0) { billingRepository.refresh() }
        }

    @Test
    fun `unauthorized test purchase pauses delivery without quarantine or automatic deferral`() =
        runTest {
            val authorizationMessage = "Review purchase authorization is required."
            outbox.values += pendingSubscription("unauthorized", "personal_monthly")
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns
                Outcome.Failure(
                    AppError.Access(
                        authorizationMessage,
                        "test_purchase_not_authorized",
                    ),
                )
            val authorizationRequired = mutableListOf<Pair<String, String>>()
            val deferred = mutableListOf<String>()

            coordinator.deliverPending(
                refreshOverview = false,
                callbacks =
                    PlayPurchaseDeliveryCallbacks(
                        onDeferred = { purchase, _ -> deferred += purchase.productId },
                        onTestAuthorizationRequired = { purchase, message ->
                            authorizationRequired += purchase.productId to message
                        },
                    ),
            )

            assertEquals(
                listOf("personal_monthly" to authorizationMessage),
                authorizationRequired,
            )
            assertTrue(deferred.isEmpty())
            assertEquals(listOf("unauthorized"), outbox.values.map(PendingPlayPurchase::purchaseToken))
            coVerify(exactly = 0) { billingRepository.refresh() }
        }

    @Test
    fun `authorization block survives coordinator recreation and explicit retry recovers once`() =
        runTest {
            outbox.values += pending("blocked")
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns
                Outcome.Failure(AppError.Access("Authorization required", "test_purchase_not_authorized"))
            coordinator.deliverPending(refreshOverview = false)
            assertTrue(outbox.values.single().testAuthorizationRequired)
            val restarted = PlayPurchaseDeliveryCoordinator(outbox, billingRepository, sessionRepository, environment, NoOpTestGate)
            repeat(4) { restarted.deliverPending(refreshOverview = false) }
            coVerify(exactly = 1) { billingRepository.verifyPurchase(any(), any(), any()) }
            assertEquals(listOf("blocked"), outbox.incremented)

            // A failed explicit retry remains blocked; automatic recovery never retries it.
            restarted.deliverPending(refreshOverview = false, retryTestAuthorization = true)
            restarted.deliverPending(refreshOverview = false)
            coVerify(exactly = 2) { billingRepository.verifyPurchase(any(), any(), any()) }
            assertTrue(outbox.values.single().testAuthorizationRequired)

            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns Outcome.Success(finalized())
            restarted.deliverPending(refreshOverview = false, retryTestAuthorization = true)
            assertTrue(outbox.values.isEmpty())
            restarted.deliverPending(refreshOverview = false, retryTestAuthorization = true)
            coVerify(exactly = 3) { billingRepository.verifyPurchase(any(), any(), any()) }
        }

    @Test
    fun `blocked purchase does not prevent another product delivery or bypass ownership on explicit retry`() =
        runTest {
            outbox.values += pending("blocked").copy(testAuthorizationRequired = true)
            outbox.values += pending("other", productId = "other-product")
            outbox.values += pending("foreign", accountId = 202).copy(testAuthorizationRequired = true)
            coEvery { billingRepository.verifyPurchase(any(), any(), any()) } returns Outcome.Success(finalized())
            coordinator.deliverPending(refreshOverview = false)
            coVerify(exactly = 1) { billingRepository.verifyPurchase("other", "other-product", PlayProductType.ONE_TIME) }
            coVerify(exactly = 0) { billingRepository.verifyPurchase("blocked", any(), any()) }
            coordinator.deliverPending(refreshOverview = false, retryTestAuthorization = true)
            assertEquals(listOf("foreign"), outbox.values.map(PendingPlayPurchase::purchaseToken))
            coVerify(exactly = 0) { billingRepository.verifyPurchase("foreign", any(), any()) }
        }

    private fun pending(
        token: String,
        environment: String = "development",
        accountId: Int = 101,
        productId: String = "product",
        createdAt: Long = 0,
    ) = PendingPlayPurchase(
        environment = environment,
        accountId = accountId,
        purchaseToken = token,
        productId = productId,
        productType = PlayProductType.ONE_TIME,
        createdAtEpochMillis = createdAt,
    )

    private fun pendingSubscription(
        token: String,
        productId: String,
    ) = pending(token = token, productId = productId).copy(productType = PlayProductType.SUBSCRIPTION)

    private fun finalized(
        status: String = "consumed",
        fulfilled: Boolean = true,
        subscriptionEntitled: Boolean = false,
    ) = GooglePlayPurchaseResult(
        verificationStatus = "verified",
        fulfilled = fulfilled,
        finalizationStatus = status,
        subscriptionEntitled = subscriptionEntitled,
    )

    private companion object {
        fun authenticated(accountId: Int): SessionState.Authenticated =
            SessionState.Authenticated(
                AuthUser(accountId, "User $accountId", "user$accountId@example.test"),
            )
    }
}

private object NoOpTestGate : PlayPurchaseDeliveryTestGate {
    override suspend fun beforeVerification(productId: String) = Unit

    override suspend fun verificationFinished(productId: String) = Unit
}

private class FakePlayPurchaseOutbox : PlayPurchaseOutbox {
    val values = mutableListOf<PendingPlayPurchase>()
    val incremented = mutableListOf<String>()

    override suspend fun entries(): List<PendingPlayPurchase> = values.toList()

    override suspend fun putIfAbsent(entry: PendingPlayPurchase): Boolean {
        if (values.any { it.purchaseToken == entry.purchaseToken }) return false
        values += entry
        return true
    }

    override suspend fun replaceReconciliationSubscription(entry: PendingPlayPurchase): Boolean {
        values.removeAll {
            it.environment == entry.environment &&
                it.accountId == entry.accountId &&
                it.productId == entry.productId &&
                it.productType == PlayProductType.SUBSCRIPTION &&
                it.reconciliationOnly &&
                it.purchaseToken != entry.purchaseToken
        }
        return putIfAbsent(entry)
    }

    override suspend fun remove(purchaseToken: String) {
        values.removeAll { it.purchaseToken == purchaseToken }
    }

    override suspend fun incrementAttempt(purchaseToken: String) {
        incremented += purchaseToken
    }

    override suspend fun clear() {
        values.clear()
    }

    override suspend fun markTestAuthorizationRequired(purchaseToken: String) {
        values.replaceAll { if (it.purchaseToken == purchaseToken) it.copy(testAuthorizationRequired = true) else it }
    }
}
