package com.johnsontech.kanbantasker.core.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class BillingPlan(
    val planCode: String,
    val displayName: String,
    val description: String? = null,
    val billingInterval: String,
    val currency: String? = null,
    val unitAmount: Int? = null,
    val features: Map<String, JsonElement> = emptyMap(),
    val checkoutAvailable: Boolean? = null,
    val checkoutUnavailableReason: String? = null,
    val entitlements: Map<String, JsonElement>? = null,
)

@Serializable
data class BillingStatus(
    val productCode: String,
    val accountId: String,
    val planCode: String? = null,
    val subscriptionStatus: String,
    val currentPeriodStart: InstantValue? = null,
    val currentPeriodEnd: InstantValue? = null,
    val cancelAtPeriodEnd: Boolean = false,
    val provider: String? = null,
    val pendingPlanCode: String? = null,
    val pendingProductId: String? = null,
    val pendingEffectiveDate: InstantValue? = null,
    val accessSource: String? = null,
    val accessGrantType: String? = null,
    val accessExpiresAt: InstantValue? = null,
    val managementMode: String? = null,
    val managementMessage: String? = null,
)

@Serializable
data class BillingEntitlements(
    val productCode: String,
    val accountId: String,
    val planCode: String? = null,
    val subscriptionStatus: String,
    val features: Map<String, JsonElement> = emptyMap(),
)

@Serializable
data class BillingAiCredits(
    val aiEnabled: Boolean = false,
    val monthlyIncludedAmount: Int = 0,
    val monthlyIncludedRemaining: Int = 0,
    val purchasedRemaining: Int = 0,
    val bonusRemaining: Int = 0,
    val otherRemaining: Int = 0,
    val used: Int = 0,
    val reserved: Int = 0,
    val totalRemaining: Int = 0,
    val refreshesAt: InstantValue? = null,
    val currentPeriodIncludedGranted: Int = 0,
    val rolledOverIncludedRemaining: Int = 0,
    val totalIncludedRemaining: Int = 0,
    val nextIncludedGrantAt: InstantValue? = null,
    val rolloverEnabled: Boolean = false,
)

@Serializable
data class AttachmentStorageUsage(
    val usedBytes: Long = 0,
    val reservedBytes: Long = 0,
    val limitBytes: Long? = null,
    val availableBytes: Long? = null,
    val attachmentsEnabled: Boolean = false,
    val percentUsed: Double? = null,
)

@Serializable
data class BillingOverview(
    val plans: List<BillingPlan> = emptyList(),
    val status: BillingStatus? = null,
    val entitlements: BillingEntitlements? = null,
    val storageUsage: AttachmentStorageUsage? = null,
    val aiCredits: BillingAiCredits? = null,
    val billingEnabled: Boolean? = null,
) {
    val unmetered: Boolean get() = billingEnabled != true && status?.subscriptionStatus == "disabled"

    val consistentBilling: Boolean
        get() = unmetered || (billingEnabled != false && status?.subscriptionStatus != "disabled")
}

@Serializable
data class GooglePlayCatalog(
    val packageName: String,
    val subscription: GooglePlaySubscriptionProduct,
    val creditPacks: List<GooglePlayCreditPack>,
)

@Serializable
data class GooglePlaySubscriptionProduct(
    val planCode: String,
    val productId: String,
    val basePlanId: String,
)

@Serializable
data class GooglePlayCreditPack(
    val packCode: String,
    val productId: String,
    val credits: Int,
)

@Serializable
data class GooglePlayPurchaseContext(
    val obfuscatedAccountId: String,
)

enum class PlayProductType(
    val wireValue: String,
) {
    SUBSCRIPTION("subscription"),
    ONE_TIME("one_time"),
}

@Serializable
data class GooglePlayPurchaseResult(
    val verificationStatus: String,
    val fulfilled: Boolean,
    val finalizationStatus: String,
    val subscriptionEntitled: Boolean = false,
    val creditsGranted: Int = 0,
    val message: String? = null,
)

sealed interface AccessState {
    data object Loading : AccessState

    data class Granted(
        /** A workspace check grants no plan, credit, storage or purchase information. */
        val overview: BillingOverview?,
    ) : AccessState

    data class Denied(
        val reason: String,
    ) : AccessState

    data class Unavailable(
        val reason: String,
    ) : AccessState
}
