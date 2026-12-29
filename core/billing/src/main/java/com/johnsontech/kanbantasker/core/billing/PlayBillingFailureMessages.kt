package com.johnsontech.kanbantasker.core.billing

import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingResult

internal object PlayBillingFailureMessages {
    fun purchase(result: BillingResult): String =
        when (result.onPurchasesUpdatedSubResponseCode) {
            BillingClient.OnPurchasesUpdatedSubResponseCode.PAYMENT_DECLINED_DUE_TO_INSUFFICIENT_FUNDS ->
                "Your payment was declined due to insufficient funds. Choose another payment method in Google Play and try again."
            BillingClient.OnPurchasesUpdatedSubResponseCode.USER_INELIGIBLE ->
                "Your Google Play account is not eligible for this purchase. Check your account in Google Play."
            else -> purchaseFallback(result)
        }

    private fun purchaseFallback(result: BillingResult): String =
        if (result.responseCode == BillingClient.BillingResponseCode.BILLING_UNAVAILABLE) {
            // Play also uses this code for account/device restrictions, without a specific decline subcode.
            "Your payment was declined or could not be completed. Check your payment method and account in Google Play and try again."
        } else {
            service(result)
        }

    fun service(result: BillingResult): String =
        result.debugMessage.takeIf(String::isNotBlank)?.take(240)
            ?: when (result.responseCode) {
                BillingClient.BillingResponseCode.SERVICE_DISCONNECTED -> "Google Play disconnected. Try again."
                BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE -> "Google Play is temporarily unavailable. Try again."
                BillingClient.BillingResponseCode.BILLING_UNAVAILABLE -> "Google Play Billing is unavailable on this device."
                BillingClient.BillingResponseCode.ITEM_UNAVAILABLE -> "This Google Play item is currently unavailable."
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> "Google Play reports that this subscription is already owned."
                else -> "Google Play is unavailable."
            }
}
