package com.johnsontech.kanbantasker.core.billing

internal object PlayPurchaseRecoveryOwnershipPolicy {
    fun inactiveOnly(
        inactiveSubscriptions: Set<String>,
        deliveredProducts: Set<String>,
    ): Set<String> = inactiveSubscriptions - deliveredProducts
}
