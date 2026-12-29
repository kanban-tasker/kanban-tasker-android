package com.johnsontech.kanbantasker.core.billing

import com.android.billingclient.api.BillingClient
import com.johnsontech.kanbantasker.core.domain.AiAvailabilityRepository

/** Only initiation is gated. The transaction delivery/recovery path does not call this policy. */
internal suspend fun newPlayPurchaseRegionDenial(
    productType: String,
    availability: AiAvailabilityRepository,
): String? {
    if (productType != BillingClient.ProductType.INAPP) return null
    val decision = availability.check()
    return if (decision.available) null else decision.message
}
