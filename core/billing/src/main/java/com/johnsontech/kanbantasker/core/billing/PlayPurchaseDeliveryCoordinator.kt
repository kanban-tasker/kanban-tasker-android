package com.johnsontech.kanbantasker.core.billing

import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.EnvironmentConfig
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.domain.BillingRepository
import com.johnsontech.kanbantasker.core.domain.SessionRepository
import com.johnsontech.kanbantasker.core.model.SessionState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class PlayPurchaseDeliveryCoordinator
    @Inject
    constructor(
        private val outbox: PlayPurchaseOutbox,
        private val billingRepository: BillingRepository,
        private val sessionRepository: SessionRepository,
        private val environment: EnvironmentConfig,
        private val testGate: PlayPurchaseDeliveryTestGate,
    ) {
        private val deliveryMutex = Mutex()

        suspend fun deliverPending(
            refreshOverview: Boolean = true,
            callbacks: PlayPurchaseDeliveryCallbacks = PlayPurchaseDeliveryCallbacks(),
            retryTestAuthorization: Boolean = false,
        ): Boolean =
            deliveryMutex.withLock {
                val authority = currentAuthority() ?: return@withLock false
                val pending = pendingPurchases(authority)
                for (purchase in pending) {
                    if (!owns(authority)) break
                    deliver(purchase, authority, callbacks, retryTestAuthorization)
                }
                if (refreshOverview && pending.isNotEmpty() && owns(authority)) billingRepository.refresh()
                pending.isNotEmpty()
            }

        private suspend fun pendingPurchases(authority: DeliveryAuthority): List<PendingPlayPurchase> =
            outbox
                .entries()
                .filter { it.environment == environment.name && it.accountId == authority.accountId }
                .sortedBy(PendingPlayPurchase::createdAtEpochMillis)

        private suspend fun deliver(
            purchase: PendingPlayPurchase,
            authority: DeliveryAuthority,
            callbacks: PlayPurchaseDeliveryCallbacks,
            retryTestAuthorization: Boolean,
        ) {
            if (purchase.testAuthorizationRequired && !retryTestAuthorization) {
                callbacks.onTestAuthorizationRequired(
                    purchase,
                    "This test purchase requires authorization for this Kanban account. " +
                        "After authorization is corrected, refresh billing to retry delivery. Do not purchase again.",
                )
                return
            }
            outbox.incrementAttempt(purchase.purchaseToken)
            testGate.beforeVerification(purchase.productId)
            try {
                val outcome =
                    billingRepository.verifyPurchase(
                        purchase.purchaseToken,
                        purchase.productId,
                        purchase.productType,
                    )
                handleOutcome(purchase, authority, outcome, callbacks)
            } finally {
                testGate.verificationFinished(purchase.productId)
            }
        }

        private suspend fun handleOutcome(
            purchase: PendingPlayPurchase,
            authority: DeliveryAuthority,
            outcome: Outcome<com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseResult>,
            callbacks: PlayPurchaseDeliveryCallbacks,
        ) {
            if (!owns(authority)) return
            when {
                outcome is Outcome.Success && outcome.value.isDurablyAccepted(purchase.productType) -> {
                    outbox.remove(purchase.purchaseToken)
                    callbacks.delivered(purchase, outcome.value.subscriptionEntitled)
                }
                outcome is Outcome.Failure && handleTerminalFailure(purchase, outcome.error, callbacks) -> Unit
                else -> {
                    val error = (outcome as? Outcome.Failure)?.error
                    if (purchase.reconciliationOnly && error is AppError.RateLimited) {
                        callbacks.onReconciliationThrottled(purchase.productId, error.retryAfterMillis)
                    }
                    callbacks.onDeferred(purchase, outcome.deferralReason())
                }
            }
        }

        private suspend fun handleTerminalFailure(
            purchase: PendingPlayPurchase,
            error: AppError,
            callbacks: PlayPurchaseDeliveryCallbacks,
        ): Boolean =
            when {
                error.isDurablyQuarantined() -> {
                    outbox.remove(purchase.purchaseToken)
                    callbacks.onNeedsSupport(purchase.productId)
                    true
                }
                error.isDurablyVoided() -> {
                    outbox.remove(purchase.purchaseToken)
                    callbacks.onVoided(purchase.productId)
                    true
                }
                error.requiresTestAuthorization() -> {
                    outbox.markTestAuthorizationRequired(purchase.purchaseToken)
                    callbacks.onTestAuthorizationRequired(purchase, error.message)
                    true
                }
                else -> false
            }

        private fun AppError.isDurablyQuarantined(): Boolean = this is AppError.Conflict && code == "google_play_purchase_quarantined"

        private fun AppError.isDurablyVoided(): Boolean = this is AppError.Conflict && code == "google_play_purchase_voided"

        private fun AppError.requiresTestAuthorization(): Boolean = this is AppError.Access && code == "test_purchase_not_authorized"

        private fun Outcome<com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseResult>.deferralReason(): PlayPurchaseDeferralReason {
            val code =
                when (val error = (this as? Outcome.Failure)?.error) {
                    is AppError.Conflict -> error.code
                    is AppError.Network -> error.code
                    else -> null
                }
            return if (code == "google_play_operation_busy") {
                PlayPurchaseDeferralReason.SERVER_PROCESSING
            } else {
                PlayPurchaseDeferralReason.TRANSIENT_FAILURE
            }
        }

        private fun currentAuthority(): DeliveryAuthority? {
            val generationBefore = sessionRepository.generation
            val session = sessionRepository.state.value as? SessionState.Authenticated ?: return null
            val generationAfter = sessionRepository.generation
            return if (generationBefore == generationAfter) {
                DeliveryAuthority(session.user.id, generationAfter)
            } else {
                null
            }
        }

        private fun owns(authority: DeliveryAuthority): Boolean = currentAuthority() == authority

        private fun com.johnsontech.kanbantasker.core.model.GooglePlayPurchaseResult.isDurablyAccepted(
            productType: com.johnsontech.kanbantasker.core.model.PlayProductType,
        ): Boolean {
            val normalizedFinalization = finalizationStatus.normalized()
            val finalized =
                normalizedFinalization in
                    setOf(
                        "not_required",
                        "acknowledged",
                        "consumed",
                        "already_finalized",
                        "finalized",
                        "complete",
                        "completed",
                    )
            // Billing returns success only after fulfillment is durable and the provider-finalization job is queued.
            // Retaining the device outbox beyond that handoff causes normal resume/query recovery to resubmit the token.
            val acceptedForServerFinalization = fulfilled && normalizedFinalization == "pending"
            return (finalized || acceptedForServerFinalization) &&
                (fulfilled || productType == com.johnsontech.kanbantasker.core.model.PlayProductType.SUBSCRIPTION)
        }

        private fun String.normalized(): String = trim().lowercase().replace('-', '_')

        private data class DeliveryAuthority(
            val accountId: Int,
            val sessionGeneration: Long,
        )
    }

internal data class PlayPurchaseDeliveryCallbacks(
    val onDelivered: suspend (PendingPlayPurchase) -> Unit = {},
    val onSubscriptionInactive: suspend (PendingPlayPurchase) -> Unit = {},
    val onDeferred: suspend (PendingPlayPurchase, PlayPurchaseDeferralReason) -> Unit = { _, _ -> },
    val onTestAuthorizationRequired: suspend (PendingPlayPurchase, String) -> Unit = { _, _ -> },
    val onNeedsSupport: suspend (String) -> Unit = {},
    val onVoided: suspend (String) -> Unit = {},
    val onReconciliationThrottled: (String, Long) -> Unit = { _, _ -> },
) {
    suspend fun delivered(
        purchase: PendingPlayPurchase,
        subscriptionEntitled: Boolean,
    ) {
        if (purchase.productType == com.johnsontech.kanbantasker.core.model.PlayProductType.SUBSCRIPTION && !subscriptionEntitled) {
            onSubscriptionInactive(purchase)
        } else {
            onDelivered(purchase)
        }
    }
}
