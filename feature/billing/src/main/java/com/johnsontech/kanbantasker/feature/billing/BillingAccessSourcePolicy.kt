package com.johnsontech.kanbantasker.feature.billing

import com.johnsontech.kanbantasker.core.model.BillingStatus

internal val BillingStatus.hasComplimentaryAccess: Boolean
    get() = accessSource.normalizedBillingValue() == "complimentary" || managementMode.normalizedBillingValue() == "complimentary"

internal val BillingStatus.hasProviderSubscription: Boolean
    get() = !hasComplimentaryAccess && accessSource.normalizedBillingValue() == "provider_subscription"

internal fun BillingStatus.renewalLabel(end: String?): String? =
    when {
        hasComplimentaryAccess -> end?.let { "Complimentary access ends $it." } ?: "Complimentary access."
        hasProviderSubscription -> providerRenewalLabel(end)
        else -> null
    }

private fun BillingStatus.providerRenewalLabel(end: String?): String? =
    when {
        cancelAtPeriodEnd && end != null -> "Cancels at the end of the period on $end."
        cancelAtPeriodEnd -> "Cancels at the end of the current period."
        subscriptionStatus.normalizedBillingValue() in setOf("active", "trialing") && end != null ->
            "Renews on $end unless canceled."
        else -> null
    }

private fun String?.normalizedBillingValue(): String = orEmpty().trim().lowercase().replace('-', '_')
