package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.model.BillingStatus
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface BillingManagementDestination {
    data object BackendPortal : BillingManagementDestination

    data class ExternalUrl(
        val url: String,
    ) : BillingManagementDestination

    data object Unavailable : BillingManagementDestination
}

data class BillingManagementPresentation(
    val label: String,
    val actionLabel: String? = null,
)

object BillingManagementPolicy {
    fun presentation(status: BillingStatus?): BillingManagementPresentation {
        if (status == null) return BillingManagementPresentation("No external subscription management is required.")
        complimentaryPresentation(status)?.let { return it }
        return when (managementProvider(status.managementMode.normalized(), status.provider.normalized())) {
            ManagementProvider.GOOGLE_PLAY ->
                BillingManagementPresentation("Managed by Google Play.", "Manage in Google Play")
            ManagementProvider.APPLE ->
                BillingManagementPresentation("Managed by the App Store.", "Manage in App Store")
            ManagementProvider.WEB -> BillingManagementPresentation("Managed on the web.", "Manage on web")
            ManagementProvider.UNAVAILABLE ->
                BillingManagementPresentation(
                    status.managementMessage?.takeIf(String::isNotBlank)
                        ?: "No external subscription management is required.",
                )
        }
    }

    private fun complimentaryPresentation(status: BillingStatus): BillingManagementPresentation? {
        if (!status.hasComplimentaryAccess) return null
        val accessLabel =
            if (status.accessGrantType.normalized() == "store_review") {
                "complimentary review access"
            } else {
                "complimentary access"
            }
        val expiration =
            status.accessExpiresAt
                ?.value
                ?.atZone(ZoneId.systemDefault())
                ?.toLocalDate()
                ?.format(ACCESS_EXPIRATION_FORMATTER)
        val label =
            buildString {
                append("Personal plan — ")
                append(accessLabel)
                if (expiration != null) append(" through $expiration")
                append(". No payment method or provider subscription is attached to this access.")
            }
        return BillingManagementPresentation(label)
    }

    fun destination(
        status: BillingStatus?,
        applicationId: String,
    ): BillingManagementDestination {
        status ?: return BillingManagementDestination.Unavailable
        val provider = status.provider.normalized()
        val mode = status.managementMode.normalized()
        return when (managementProvider(mode, provider)) {
            ManagementProvider.GOOGLE_PLAY ->
                BillingManagementDestination.ExternalUrl(
                    googlePlaySubscriptionsUrl(applicationId),
                )
            ManagementProvider.APPLE ->
                BillingManagementDestination.ExternalUrl("https://apps.apple.com/account/subscriptions")
            ManagementProvider.WEB ->
                BillingManagementDestination.BackendPortal
            ManagementProvider.UNAVAILABLE -> BillingManagementDestination.Unavailable
        }
    }

    fun googlePlaySubscriptionsUrl(applicationId: String): String =
        "https://play.google.com/store/account/subscriptions?package=$applicationId"

    fun canPurchase(
        status: BillingStatus?,
        isOneTime: Boolean,
    ): Boolean {
        status ?: return false
        if (isOneTime) return true
        if (status.hasComplimentaryAccess) {
            return false
        }
        val paidStatus =
            status.subscriptionStatus.normalized() in
                setOf("active", "trialing", "past_due", "unpaid", "paused")
        val paidPlan = !status.planCode.isNullOrBlank() && status.planCode != "free"
        return !(paidStatus && paidPlan && !status.provider.isNullOrBlank())
    }

    private fun String?.normalized(): String = orEmpty().trim().lowercase().replace('-', '_')

    private fun managementProvider(
        mode: String,
        provider: String,
    ): ManagementProvider =
        PROVIDERS_BY_MODE[mode]
            ?: PROVIDERS_BY_NAME[provider]
            ?: ManagementProvider.UNAVAILABLE

    private enum class ManagementProvider {
        GOOGLE_PLAY,
        APPLE,
        WEB,
        UNAVAILABLE,
    }

    private val PROVIDERS_BY_MODE =
        mapOf(
            "play_store" to ManagementProvider.GOOGLE_PLAY,
            "app_store" to ManagementProvider.APPLE,
            "apple_app_store" to ManagementProvider.APPLE,
            "web" to ManagementProvider.WEB,
            "hosted" to ManagementProvider.WEB,
            "billing_portal" to ManagementProvider.WEB,
            "portal" to ManagementProvider.WEB,
            "complimentary" to ManagementProvider.UNAVAILABLE,
        )

    private val PROVIDERS_BY_NAME =
        mapOf(
            "google_play" to ManagementProvider.GOOGLE_PLAY,
            "apple" to ManagementProvider.APPLE,
            "stripe" to ManagementProvider.WEB,
            "paypal" to ManagementProvider.WEB,
        )

    private val ACCESS_EXPIRATION_FORMATTER =
        DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.US)
}
