package com.johnsontech.kanbantasker.core.billing

import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.ProductDetails
import com.johnsontech.kanbantasker.core.common.AppError
import com.johnsontech.kanbantasker.core.common.Outcome
import com.johnsontech.kanbantasker.core.model.GooglePlayCatalog

internal fun preparePlayProduct(
    details: ProductDetails,
    catalog: GooglePlayCatalog,
): Outcome<BillingFlowParams.ProductDetailsParams> {
    val builder = BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(details)
    if (details.productType == BillingClient.ProductType.SUBS) {
        val offer =
            details.subscriptionOfferDetails.orEmpty().firstOrNull { it.basePlanId == catalog.subscription.basePlanId }
                ?: return Outcome.Failure(AppError.Unexpected("The configured subscription base plan is unavailable."))
        builder.setOfferToken(offer.offerToken)
    }
    return Outcome.Success(builder.build())
}
