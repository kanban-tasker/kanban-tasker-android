package com.johnsontech.kanbantasker.core.billing

import com.johnsontech.kanbantasker.core.model.PlayProductType
import java.time.Instant

data class PlayStoreOffer(
    val productId: String,
    val productType: PlayProductType,
    val title: String,
    val description: String,
    val formattedPrice: String,
    val basePlanId: String? = null,
    val planCode: String? = null,
)

sealed interface PlayStoreState {
    data object Disabled : PlayStoreState

    data object Connecting : PlayStoreState

    data object Ready : PlayStoreState

    data class Unavailable(
        val message: String,
    ) : PlayStoreState
}

sealed interface PlayPurchaseEvent {
    data class Pending(
        val productId: String,
    ) : PlayPurchaseEvent

    data class Delivered(
        val productId: String,
    ) : PlayPurchaseEvent

    data class DeliveryDeferred(
        val productId: String,
        val reason: PlayPurchaseDeferralReason = PlayPurchaseDeferralReason.TRANSIENT_FAILURE,
    ) : PlayPurchaseEvent

    data class TestPurchaseAuthorizationRequired(
        val productId: String,
        val message: String,
    ) : PlayPurchaseEvent

    data class SubscriptionInactive(
        val productId: String,
    ) : PlayPurchaseEvent

    data class OwnedSubscriptionNeedsSync(
        val productId: String,
        val message: String =
            "Google Play still considers this subscription owned, but Personal access is not active yet. " +
                "You will not be charged again; manage the existing subscription or retry after Google Play finishes updating.",
    ) : PlayPurchaseEvent

    data class Canceled(
        val productId: String? = null,
    ) : PlayPurchaseEvent

    data class Failed(
        val message: String,
    ) : PlayPurchaseEvent

    data class NeedsSupport(
        val productId: String,
        val message: String = "This purchase could not be delivered safely. Contact support before purchasing it again.",
    ) : PlayPurchaseEvent

    data class Voided(
        val productId: String,
        val message: String = "Google Play canceled this purchase. No credits were added.",
    ) : PlayPurchaseEvent
}

enum class PlayPurchaseDeferralReason {
    SERVER_PROCESSING,
    TRANSIENT_FAILURE,
}

data class PlayPurchaseRecoveryResult(
    val recognizedProductIds: Set<String> = emptySet(),
    val pendingProductIds: Set<String> = emptySet(),
    val stagedProductIds: Set<String> = emptySet(),
    val deliveredProductIds: Set<String> = emptySet(),
    val inactiveSubscriptionProductIds: Set<String> = emptySet(),
    val unverifiedSubscriptionProductIds: Set<String> = emptySet(),
    val unavailableMessage: String? = null,
    val authorizationBlockedProductIds: Set<String> = emptySet(),
    // A voided or deferred outbox entry can require a refresh without populating any product set.
    val hadPendingDelivery: Boolean = false,
    val verificationRetryAt: Map<String, Instant> = emptyMap(),
) {
    val available: Boolean = unavailableMessage == null
}

internal data class PendingPlayPurchase(
    val environment: String,
    val accountId: Int,
    val purchaseToken: String,
    val productId: String,
    val productType: PlayProductType,
    val createdAtEpochMillis: Long,
    val attempts: Int = 0,
    val reconciliationOnly: Boolean = false,
    val testAuthorizationRequired: Boolean = false,
)

internal data class PlayPurchaseSelectionCandidate<T>(
    val value: T,
    val productId: String,
    val productType: PlayProductType,
    val purchaseTimeMillis: Long,
)

internal object PlayPurchaseSelectionPolicy {
    fun <T> select(candidates: List<PlayPurchaseSelectionCandidate<T>>): List<T> {
        val oneTime = candidates.filter { it.productType == PlayProductType.ONE_TIME }
        val subscriptions =
            candidates
                .filter { it.productType == PlayProductType.SUBSCRIPTION }
                .groupBy(PlayPurchaseSelectionCandidate<T>::productId)
                .values
                .mapNotNull { values -> values.maxByOrNull(PlayPurchaseSelectionCandidate<T>::purchaseTimeMillis) }
        return (oneTime + subscriptions).sortedBy(PlayPurchaseSelectionCandidate<T>::purchaseTimeMillis).map { it.value }
    }
}

internal object PlayPurchaseStagingPolicy {
    fun shouldStage(
        productType: PlayProductType,
        acknowledged: Boolean,
        completedLocally: Boolean,
        reconcileAcknowledgedSubscription: Boolean = false,
        reconciliationThrottled: Boolean = false,
    ): Boolean =
        when {
            completedLocally && (!reconcileAcknowledgedSubscription || reconciliationThrottled) -> false
            productType == PlayProductType.SUBSCRIPTION && reconcileAcknowledgedSubscription -> true
            productType == PlayProductType.SUBSCRIPTION && acknowledged -> false
            else -> true
        }
}
